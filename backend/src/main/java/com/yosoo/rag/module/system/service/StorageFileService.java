package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.util.FileMagicUtil;
import com.yosoo.rag.common.util.MaskingUtil;
import com.yosoo.rag.module.system.dto.StorageConfigRequest;
import com.yosoo.rag.module.system.entity.SysFileRecord;
import com.yosoo.rag.module.system.entity.SysStorageConfig;
import com.yosoo.rag.module.system.mapper.SysFileRecordMapper;
import com.yosoo.rag.module.system.mapper.SysStorageConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class StorageFileService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    private final SysStorageConfigMapper storageConfigMapper;
    private final SysFileRecordMapper fileRecordMapper;
    private final SysConfigService configService;
    private final YosooProperties properties;

    public record FileDownload(SysFileRecord record, Resource resource) {
    }

    public List<SysStorageConfig> listStorageConfigs() {
        return storageConfigMapper.selectList(new LambdaQueryWrapper<SysStorageConfig>()
                        .orderByDesc(SysStorageConfig::getIsDefault)
                        .orderByAsc(SysStorageConfig::getId))
                .stream()
                .map(this::maskCopy)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public SysStorageConfig createStorageConfig(StorageConfigRequest req, LoginUser operator) {
        if (Boolean.TRUE.equals(req.getIsDefault())) {
            clearDefaultStorage();
        }
        SysStorageConfig cfg = new SysStorageConfig();
        cfg.setName(req.getName().trim());
        cfg.setProvider(req.getProvider().trim().toUpperCase());
        cfg.setEndpoint(req.getEndpoint());
        cfg.setBucket(req.getBucket());
        cfg.setRegion(req.getRegion());
        cfg.setAccessKey(req.getAccessKey());
        cfg.setSecretKey(req.getSecretKey());
        cfg.setBasePath(StringUtils.hasText(req.getBasePath()) ? req.getBasePath().trim() : properties.getStorage().getLocalDir());
        cfg.setPublicDomain(req.getPublicDomain());
        cfg.setIsDefault(Boolean.TRUE.equals(req.getIsDefault()));
        cfg.setEnabled(req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE);
        cfg.setRemark(req.getRemark());
        cfg.setUpdatedAt(LocalDateTime.now());
        storageConfigMapper.insert(cfg);
        return maskCopy(cfg);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysStorageConfig updateStorageConfig(Long id, StorageConfigRequest req, LoginUser operator) {
        SysStorageConfig existing = storageConfigMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存储配置不存在");
        }
        if (Boolean.TRUE.equals(req.getIsDefault()) && !Boolean.TRUE.equals(existing.getIsDefault())) {
            clearDefaultStorage();
            existing.setIsDefault(true);
        } else if (req.getIsDefault() != null && !req.getIsDefault() && Boolean.TRUE.equals(existing.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请先将其他配置设为默认，再取消当前默认存储");
        }
        existing.setName(req.getName().trim());
        existing.setProvider(req.getProvider().trim().toUpperCase());
        existing.setEndpoint(req.getEndpoint());
        existing.setBucket(req.getBucket());
        existing.setRegion(req.getRegion());
        existing.setAccessKey(req.getAccessKey());
        if (StringUtils.hasText(req.getSecretKey()) && !req.getSecretKey().contains("****")) {
            existing.setSecretKey(req.getSecretKey().trim());
        }
        if (StringUtils.hasText(req.getBasePath())) {
            existing.setBasePath(req.getBasePath().trim());
        }
        existing.setPublicDomain(req.getPublicDomain());
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled());
        }
        existing.setRemark(req.getRemark());
        existing.setUpdatedAt(LocalDateTime.now());
        storageConfigMapper.updateById(existing);
        return maskCopy(existing);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteStorageConfig(Long id, LoginUser operator) {
        SysStorageConfig existing = storageConfigMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存储配置不存在");
        }
        if (Boolean.TRUE.equals(existing.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "默认存储配置不可删除");
        }
        storageConfigMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysStorageConfig setDefaultStorage(Long id, LoginUser operator) {
        SysStorageConfig target = storageConfigMapper.selectById(id);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存储配置不存在");
        }
        clearDefaultStorage();
        target.setIsDefault(true);
        target.setEnabled(true);
        target.setUpdatedAt(LocalDateTime.now());
        storageConfigMapper.updateById(target);
        return maskCopy(target);
    }

    public Map<String, Object> testStorageConnection(Long id) {
        SysStorageConfig cfg = storageConfigMapper.selectById(id);
        if (cfg == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存储配置不存在");
        }
        long startMs = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", cfg.getId());
        result.put("name", cfg.getName());
        result.put("provider", cfg.getProvider());

        if ("LOCAL".equalsIgnoreCase(cfg.getProvider())) {
            String dir = StringUtils.hasText(cfg.getBasePath()) ? cfg.getBasePath() : properties.getStorage().getLocalDir();
            try {
                Path path = Paths.get(dir).toAbsolutePath().normalize();
                Files.createDirectories(path);
                Path probe = path.resolve(".yosoo-probe-" + UUID.randomUUID());
                Files.writeString(probe, "ok");
                Files.deleteIfExists(probe);
                result.put("ok", true);
                result.put("message", "本地存储目录读写校验通过: " + path);
            } catch (Exception ex) {
                result.put("ok", false);
                result.put("message", "本地目录不可写: " + ex.getMessage());
            }
        } else {
            List<String> issues = new java.util.ArrayList<>();
            if (!StringUtils.hasText(cfg.getEndpoint())) {
                issues.add("Endpoint 未配置");
            } else {
                try {
                    URI uri = URI.create(cfg.getEndpoint().trim());
                    String scheme = uri.getScheme();
                    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme) || !StringUtils.hasText(uri.getHost())) {
                        issues.add("Endpoint 须为合法的 http/https 地址");
                    }
                } catch (Exception ex) {
                    issues.add("Endpoint URL 格式无效");
                }
            }
            if (!StringUtils.hasText(cfg.getBucket())) {
                issues.add("Bucket 名称未配置");
            }
            if (!StringUtils.hasText(cfg.getAccessKey()) || !StringUtils.hasText(cfg.getSecretKey())) {
                issues.add("AccessKey / SecretKey 凭证不完整");
            }
            if (issues.isEmpty()) {
                result.put("ok", true);
                result.put("message", cfg.getProvider() + " 配置格式与凭证校验通过（Endpoint: " + cfg.getEndpoint() + ", Bucket: " + cfg.getBucket() + "）");
            } else {
                result.put("ok", false);
                result.put("message", "配置校验未通过: " + String.join("；", issues));
            }
        }
        result.put("costMs", Math.max(0L, System.currentTimeMillis() - startMs));
        result.put("checkedAt", LocalDateTime.now());
        return result;
    }

    public PageResult<SysFileRecord> pageFiles(String keyword, String bizModule, String fileExt, int pageNum, int pageSize) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(pageSize, 100));
        LambdaQueryWrapper<SysFileRecord> wrapper = new LambdaQueryWrapper<SysFileRecord>()
                .orderByDesc(SysFileRecord::getCreatedAt, SysFileRecord::getId);
        if (StringUtils.hasText(bizModule)) {
            wrapper.eq(SysFileRecord::getBizModule, bizModule.trim().toUpperCase());
        }
        if (StringUtils.hasText(fileExt)) {
            wrapper.eq(SysFileRecord::getFileExt, fileExt.trim().toLowerCase(Locale.ROOT));
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(SysFileRecord::getOriginalName, kw)
                    .or().like(SysFileRecord::getUploaderName, kw)
                    .or().like(SysFileRecord::getSha256, kw));
        }
        Page<SysFileRecord> page = fileRecordMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return PageResult.of(page.getRecords(), page.getTotal(), safePage, safeSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public SysFileRecord uploadFile(MultipartFile file, String bizModule, LoginUser user) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.FILE_INVALID, "上传文件不能为空");
        }
        String originalName = sanitizeFilename(file.getOriginalFilename());
        String ext = extractExt(originalName);
        Set<String> allowedExts = parseAllowedExts(
                configService.getString("file.allowed_exts", "pdf,doc,docx,md,txt,xls,xlsx,png,jpg,jpeg"));
        if (!StringUtils.hasText(ext) || !allowedExts.contains(ext)) {
            throw new BusinessException(ErrorCode.FILE_INVALID, "不允许上传的文件格式: " + (StringUtils.hasText(ext) ? ext : "无后缀"));
        }

        int maxSizeMb = Math.max(1, configService.getInt("file.max_size_mb", 20));
        long maxBytes = maxSizeMb * 1024L * 1024L;
        if (file.getSize() > maxBytes) {
            throw new BusinessException(ErrorCode.FILE_INVALID, "文件大小超过限制 (" + maxSizeMb + " MB)");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "读取上传文件失败: " + ex.getMessage());
        }
        FileMagicUtil.validateMagicBytes(ext, bytes);

        String module = StringUtils.hasText(bizModule) ? bizModule.trim().toUpperCase() : "SYSTEM";
        String storedName = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        String monthDir = LocalDate.now().format(MONTH_FMT);
        String sha256 = sha256Hex(bytes);

        Path targetDir = Paths.get(properties.getStorage().getLocalDir(), module.toLowerCase(Locale.ROOT), monthDir)
                .toAbsolutePath().normalize();
        Path targetFile = targetDir.resolve(storedName);
        try {
            Files.createDirectories(targetDir);
            Files.write(targetFile, bytes);
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "保存文件到本地存储失败: " + ex.getMessage());
        }

        SysFileRecord record = new SysFileRecord();
        record.setOriginalName(originalName);
        record.setStoredName(storedName);
        record.setFileExt(ext);
        record.setFileSize((long) bytes.length);
        record.setSha256(sha256);
        record.setStorageProvider("LOCAL");
        record.setStoragePath(targetFile.toString());
        record.setBizModule(module);
        record.setUploaderId(user != null ? user.getUserId() : null);
        record.setUploaderName(user != null ? user.getNickname() : "system");
        record.setCreatedAt(LocalDateTime.now());
        fileRecordMapper.insert(record);
        return record;
    }

    public FileDownload downloadFile(Long id) {
        SysFileRecord record = fileRecordMapper.selectById(id);
        if (record == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件记录不存在");
        }
        Path path = Paths.get(record.getStoragePath());
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "存储文件不存在或已被移除");
        }
        return new FileDownload(record, new FileSystemResource(path));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteFile(Long id, LoginUser user) {
        SysFileRecord record = fileRecordMapper.selectById(id);
        if (record == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件记录不存在");
        }
        if (StringUtils.hasText(record.getStoragePath())) {
            try {
                Files.deleteIfExists(Paths.get(record.getStoragePath()));
            } catch (IOException ex) {
                log.warn("删除物理文件失败 ({}): {}", record.getStoragePath(), ex.getMessage());
            }
        }
        fileRecordMapper.deleteById(id);
    }

    public Map<String, Object> getFileStats() {
        List<SysFileRecord> all = fileRecordMapper.selectList(null);
        long totalSize = 0L;
        Map<String, Long> byExt = new LinkedHashMap<>();
        for (SysFileRecord r : all) {
            totalSize += r.getFileSize() != null ? r.getFileSize() : 0L;
            String ext = StringUtils.hasText(r.getFileExt()) ? r.getFileExt().toLowerCase(Locale.ROOT) : "unknown";
            byExt.merge(ext, 1L, Long::sum);
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalFiles", all.size());
        stats.put("totalSizeBytes", totalSize);
        stats.put("byExt", byExt);
        return stats;
    }

    private void clearDefaultStorage() {
        storageConfigMapper.update(null, new LambdaUpdateWrapper<SysStorageConfig>()
                .eq(SysStorageConfig::getIsDefault, true)
                .set(SysStorageConfig::getIsDefault, false));
    }

    private SysStorageConfig maskCopy(SysStorageConfig src) {
        SysStorageConfig copy = new SysStorageConfig();
        copy.setId(src.getId());
        copy.setName(src.getName());
        copy.setProvider(src.getProvider());
        copy.setEndpoint(src.getEndpoint());
        copy.setBucket(src.getBucket());
        copy.setRegion(src.getRegion());
        copy.setAccessKey(src.getAccessKey());
        copy.setSecretKey(MaskingUtil.maskSecret(src.getSecretKey()));
        copy.setBasePath(src.getBasePath());
        copy.setPublicDomain(src.getPublicDomain());
        copy.setIsDefault(src.getIsDefault());
        copy.setEnabled(src.getEnabled());
        copy.setRemark(src.getRemark());
        copy.setUpdatedAt(src.getUpdatedAt());
        return copy;
    }

    private String sanitizeFilename(String name) {
        if (!StringUtils.hasText(name)) {
            return "unnamed";
        }
        String normalized = name.replace("\\", "/");
        int slash = normalized.lastIndexOf('/');
        String base = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        base = base.replace("..", "").trim();
        return StringUtils.hasText(base) ? base : "unnamed";
    }

    private String extractExt(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    private Set<String> parseAllowedExts(String csv) {
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    private String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "计算文件摘要失败");
        }
    }
}
