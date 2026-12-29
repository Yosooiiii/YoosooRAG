package com.yosoo.rag.module.rag.pipeline;

import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentOcrService {

    private static final int MAX_OCR_PAGES = 15;
    private static final Set<String> IMAGE_EXTS = Set.of("png", "jpg", "jpeg", "webp", "bmp", "tif", "tiff");

    private static final String OCR_PROOFREAD_SYSTEM_PROMPT = """
            你是企业中文公文与制度扫描件 OCR 校对排版专家。
            用户提供的是通过 OCR 引擎从扫描 PDF/图片中识别出来的原始文本，可能存在红章遮挡乱码、个别错别字、多余空格或异常断行。
            请你严格遵守以下规则整理文本：
            1. 忠实还原原文含义，修复明显的 OCR 错别字、合并被截断的中文句子、去除印章导致的无意义噪点字符；
            2. 严禁增删或篡改任何文号、日期、天数、金额、比例、部门名称与条款规定；
            3. 使用清晰规范的 Markdown 标题、编号列表与段落排版输出；
            4. 直接输出整理后的正文，不要附加任何解释性前后缀。
            """;

    private final YosooProperties properties;
    private final ObjectProvider<LlmProviderService> llmProviderServiceProvider;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;

    public boolean isImageExtension(String ext) {
        return ext != null && IMAGE_EXTS.contains(ext.toLowerCase(Locale.ROOT));
    }

    public String extractAndCleanText(byte[] bytes, String filename) {
        String ext = resolveExt(filename);
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("yosoo-ocr-");
            String rawOcr;
            if ("pdf".equals(ext)) {
                rawOcr = ocrPdf(bytes, tempDir);
            } else if (isImageExtension(ext)) {
                Path imgPath = tempDir.resolve("input." + ext);
                Files.write(imgPath, bytes);
                rawOcr = runTesseract(imgPath);
            } else {
                return "";
            }

            if (!StringUtils.hasText(rawOcr)) {
                return "";
            }
            String normalized = normalizeOcrWhitespace(rawOcr);
            log.info("OCR 原始识别完成: file={}, rawChars={}", filename, normalized.length());
            return polishWithDeepSeek(normalized, filename);
        } catch (Exception ex) {
            log.warn("扫描件 OCR 识别异常: file={}, err={}", filename, ex.getMessage());
            return "";
        } finally {
            deleteRecursively(tempDir);
        }
    }

    private String ocrPdf(byte[] pdfBytes, Path tempDir) throws IOException, InterruptedException {
        Path pdfPath = tempDir.resolve("source.pdf");
        Files.write(pdfPath, pdfBytes);

        ProcessBuilder pb = new ProcessBuilder(
                "pdftoppm", "-png", "-r", "220", "-l", String.valueOf(MAX_OCR_PAGES),
                pdfPath.toAbsolutePath().toString(),
                tempDir.resolve("page").toAbsolutePath().toString()
        );
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = p.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            log.warn("pdftoppm 渲染 PDF 超时");
            return "";
        }
        if (p.exitValue() != 0) {
            log.warn("pdftoppm 执行失败 (code={}): {}", p.exitValue(), output);
            return "";
        }

        List<Path> pageImages;
        try (Stream<Path> s = Files.list(tempDir)) {
            pageImages = s.filter(f -> f.getFileName().toString().startsWith("page-")
                            && f.getFileName().toString().endsWith(".png"))
                    .sorted(Comparator.comparing(f -> f.getFileName().toString()))
                    .toList();
        }
        if (pageImages.isEmpty()) {
            return "";
        }

        StringBuilder allText = new StringBuilder();
        for (int i = 0; i < pageImages.size(); i++) {
            String pageText = runTesseract(pageImages.get(i));
            if (StringUtils.hasText(pageText)) {
                if (pageImages.size() > 1) {
                    allText.append("\n\n--- 第 ").append(i + 1).append(" 页 ---\n\n");
                }
                allText.append(pageText.trim());
            }
        }
        return allText.toString().trim();
    }

    private String runTesseract(Path imagePath) throws IOException, InterruptedException {
        String lang = Files.exists(Path.of("/usr/share/tessdata/eng.traineddata")) ? "chi_sim+eng" : "chi_sim";
        ProcessBuilder pb = new ProcessBuilder(
                "tesseract",
                imagePath.toAbsolutePath().toString(),
                "stdout",
                "-l", lang,
                "--psm", "6"
        );
        pb.redirectErrorStream(false);
        Process p = pb.start();
        String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = p.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            log.warn("tesseract OCR 超时: {}", imagePath.getFileName());
            return "";
        }
        if (p.exitValue() != 0) {
            log.warn("tesseract 执行失败 (code={}): {}", p.exitValue(), stderr);
            return "";
        }
        return stdout.trim();
    }

    private String polishWithDeepSeek(String rawOcrText, String filename) {
        if (properties.getAi().isMockEnabled() || rawOcrText.length() > 16000) {
            return rawOcrText;
        }
        try {
            ChatClient client = resolveChatClient();
            if (client == null) {
                return rawOcrText;
            }
            String userPrompt = "【扫描件文件名】" + filename + "\n\n【OCR 原始识别文本】\n" + rawOcrText;
            String polished = client.prompt()
                    .system(OCR_PROOFREAD_SYSTEM_PROMPT)
                    .user(userPrompt)
                    .call()
                    .content();
            if (StringUtils.hasText(polished) && polished.trim().length() >= Math.min(20, rawOcrText.length() / 2)) {
                log.info("DeepSeek OCR 校对排版完成: file={}, polishedChars={}", filename, polished.trim().length());
                return polished.trim();
            }
        } catch (Exception ex) {
            log.warn("DeepSeek OCR 校对失败，降级返回原始 OCR 文本: {}", ex.getMessage());
        }
        return rawOcrText;
    }

    private ChatClient resolveChatClient() {
        LlmProviderService providerSvc = llmProviderServiceProvider.getIfAvailable();
        if (providerSvc != null) {
            return providerSvc.buildChatClient(null, null, 0.1, 4096);
        }
        ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
        return builder != null ? builder.build() : null;
    }

    private String normalizeOcrWhitespace(String raw) {
        return raw.replace("\r\n", "\n")
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private String resolveExt(String filename) {
        if (filename == null) {
            return "";
        }
        int idx = filename.lastIndexOf('.');
        return (idx >= 0 && idx < filename.length() - 1) ? filename.substring(idx + 1).toLowerCase(Locale.ROOT) : "";
    }

    private void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
