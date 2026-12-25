package com.yosoo.rag.module.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.util.MaskingUtil;
import com.yosoo.rag.module.agent.dto.LlmProviderRequest;
import com.yosoo.rag.module.agent.entity.LlmProvider;
import com.yosoo.rag.module.agent.mapper.LlmProviderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class LlmProviderService {

    private static final String ENV_KEY_DISPLAY = "ENV(已配置环境变量)";
    private static final String PLACEHOLDER_KEY = "demo-placeholder-key";

    private final LlmProviderMapper providerMapper;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;

    @Value("${spring.ai.openai.api-key:}")
    private String envApiKey;

    @Value("${spring.ai.openai.base-url:https://api.deepseek.com}")
    private String envBaseUrl;

    @Value("${spring.ai.openai.chat.options.model:deepseek-chat}")
    private String envChatModel;

    public List<LlmProvider> listAllMasked() {
        return providerMapper.selectList(new LambdaQueryWrapper<LlmProvider>()
                        .orderByDesc(LlmProvider::getIsDefault)
                        .orderByAsc(LlmProvider::getId))
                .stream()
                .map(this::toMaskedCopy)
                .toList();
    }

    public List<LlmProvider> listAvailableForUsers() {
        return providerMapper.selectList(new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getEnabled, true)
                        .orderByDesc(LlmProvider::getIsDefault)
                        .orderByAsc(LlmProvider::getId))
                .stream()
                .map(this::toPublicCopy)
                .toList();
    }

    public LlmProvider getById(Long id) {
        return id == null ? null : providerMapper.selectById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public LlmProvider create(LlmProviderRequest req, LoginUser operator) {
        String code = StringUtils.hasText(req.getProviderCode())
                ? req.getProviderCode().trim()
                : "llm_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Long dup = providerMapper.selectCount(new LambdaQueryWrapper<LlmProvider>()
                .eq(LlmProvider::getProviderCode, code));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "供应商编码已存在: " + code);
        }

        boolean isDefault = Boolean.TRUE.equals(req.getIsDefault());
        if (isDefault) {
            clearDefaultFlag();
        }

        LocalDateTime now = LocalDateTime.now();
        LlmProvider entity = new LlmProvider();
        entity.setProviderCode(code);
        entity.setName(req.getName().trim());
        entity.setProviderType(StringUtils.hasText(req.getProviderType())
                ? req.getProviderType().trim().toUpperCase() : "OPENAI_COMPAT");
        entity.setBaseUrl(req.getBaseUrl().trim());
        entity.setApiKey(isPreservedKeyInput(req.getApiKey()) ? "" : req.getApiKey().trim());
        entity.setChatModel(req.getChatModel().trim());
        entity.setAvailableModels(StringUtils.hasText(req.getAvailableModels())
                ? req.getAvailableModels().trim() : req.getChatModel().trim());
        entity.setIsDefault(isDefault);
        entity.setEnabled(isDefault ? Boolean.TRUE : (req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE));
        entity.setRemark(req.getRemark());
        entity.setUpdatedBy(operator != null ? operator.getUsername() : "system");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        providerMapper.insert(entity);
        return toMaskedCopy(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public LlmProvider update(Long id, LlmProviderRequest req, LoginUser operator) {
        LlmProvider existing = providerMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型供应商配置不存在");
        }
        if (StringUtils.hasText(req.getProviderCode())) {
            String code = req.getProviderCode().trim();
            if (!code.equals(existing.getProviderCode())) {
                Long dup = providerMapper.selectCount(new LambdaQueryWrapper<LlmProvider>()
                        .eq(LlmProvider::getProviderCode, code)
                        .ne(LlmProvider::getId, id));
                if (dup != null && dup > 0) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "供应商编码已存在: " + code);
                }
                existing.setProviderCode(code);
            }
        }
        if (Boolean.FALSE.equals(req.getEnabled()) && Boolean.TRUE.equals(existing.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能停用默认模型供应商，请先切换其他供应商为默认");
        }

        existing.setName(req.getName().trim());
        if (StringUtils.hasText(req.getProviderType())) {
            existing.setProviderType(req.getProviderType().trim().toUpperCase());
        }
        existing.setBaseUrl(req.getBaseUrl().trim());
        if (!isPreservedKeyInput(req.getApiKey())) {
            existing.setApiKey(req.getApiKey().trim());
        }
        existing.setChatModel(req.getChatModel().trim());
        if (req.getAvailableModels() != null) {
            existing.setAvailableModels(req.getAvailableModels().trim());
        }
        if (req.getRemark() != null) {
            existing.setRemark(req.getRemark());
        }
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled());
        }
        if (Boolean.TRUE.equals(req.getIsDefault())) {
            clearDefaultFlag();
            existing.setIsDefault(Boolean.TRUE);
            existing.setEnabled(Boolean.TRUE);
        }
        existing.setUpdatedBy(operator != null ? operator.getUsername() : "system");
        existing.setUpdatedAt(LocalDateTime.now());
        providerMapper.updateById(existing);
        return toMaskedCopy(existing);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        LlmProvider existing = providerMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型供应商配置不存在");
        }
        if (Boolean.TRUE.equals(existing.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "默认模型供应商不允许删除，请先将其他供应商设为默认");
        }
        providerMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public LlmProvider setDefault(Long id) {
        LlmProvider existing = providerMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型供应商配置不存在");
        }
        clearDefaultFlag();
        existing.setIsDefault(Boolean.TRUE);
        existing.setEnabled(Boolean.TRUE);
        existing.setUpdatedAt(LocalDateTime.now());
        providerMapper.updateById(existing);
        return toMaskedCopy(existing);
    }

    @Transactional(rollbackFor = Exception.class)
    public LlmProvider toggleEnabled(Long id, boolean enabled) {
        LlmProvider existing = providerMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型供应商配置不存在");
        }
        if (!enabled && Boolean.TRUE.equals(existing.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能停用默认模型供应商，请先切换其他供应商为默认");
        }
        existing.setEnabled(enabled);
        existing.setUpdatedAt(LocalDateTime.now());
        providerMapper.updateById(existing);
        return toMaskedCopy(existing);
    }

    public Map<String, Object> testConnection(Long id) {
        LlmProvider provider = providerMapper.selectById(id);
        if (provider == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "模型供应商配置不存在");
        }
        long startMs = System.currentTimeMillis();
        String model = StringUtils.hasText(provider.getChatModel()) ? provider.getChatModel().trim() : envChatModel;
        try {
            ChatClient client = buildChatClientForProvider(provider, model, 0.1, 32);
            String reply = client.prompt().user("Reply with OK only.").call().content();
            long latencyMs = System.currentTimeMillis() - startMs;
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("ok", true);
            res.put("latencyMs", latencyMs);
            res.put("reply", reply != null ? reply.trim() : "");
            res.put("model", model);
            return res;
        } catch (Exception ex) {
            long latencyMs = System.currentTimeMillis() - startMs;
            log.warn("LLM provider connectivity test failed [{}]: {}", provider.getProviderCode(), ex.getMessage());
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("ok", false);
            res.put("latencyMs", latencyMs);
            res.put("error", ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            return res;
        }
    }

    public ChatClient buildChatClient(Long providerId, String modelOverride, Double temperature, Integer maxTokens) {
        LlmProvider provider = resolveProvider(providerId);
        if (provider == null) {
            return chatClientBuilderProvider.getObject().build();
        }
        return buildChatClientForProvider(provider, modelOverride, temperature, maxTokens);
    }

    private LlmProvider resolveProvider(Long providerId) {
        if (providerId != null) {
            LlmProvider target = providerMapper.selectById(providerId);
            if (target != null && Boolean.TRUE.equals(target.getEnabled())) {
                return target;
            }
        }
        LlmProvider defaultProvider = providerMapper.selectOne(new LambdaQueryWrapper<LlmProvider>()
                .eq(LlmProvider::getEnabled, true)
                .eq(LlmProvider::getIsDefault, true)
                .orderByAsc(LlmProvider::getId)
                .last("LIMIT 1"));
        if (defaultProvider != null) {
            return defaultProvider;
        }
        return providerMapper.selectOne(new LambdaQueryWrapper<LlmProvider>()
                .eq(LlmProvider::getEnabled, true)
                .orderByAsc(LlmProvider::getId)
                .last("LIMIT 1"));
    }

    private ChatClient buildChatClientForProvider(LlmProvider provider, String modelOverride,
                                                  Double temperature, Integer maxTokens) {
        String effectiveKey = resolveEffectiveApiKey(provider);
        String cleanBaseUrl = normalizeBaseUrl(
                StringUtils.hasText(provider.getBaseUrl()) ? provider.getBaseUrl() : envBaseUrl);
        String effectiveModel = StringUtils.hasText(modelOverride)
                ? modelOverride.trim()
                : (StringUtils.hasText(provider.getChatModel()) ? provider.getChatModel().trim() : envChatModel);

        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(cleanBaseUrl)
                .apiKey(effectiveKey)
                .build();
        OpenAiChatOptions.Builder opt = OpenAiChatOptions.builder().model(effectiveModel);
        if (temperature != null) {
            opt.temperature(temperature);
        }
        if (maxTokens != null && maxTokens > 0) {
            opt.maxTokens(maxTokens);
        }
        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(opt.build())
                .build();
        return ChatClient.create(chatModel);
    }

    private String resolveEffectiveApiKey(LlmProvider provider) {
        if (StringUtils.hasText(provider.getApiKey())) {
            return provider.getApiKey().trim();
        }
        if (StringUtils.hasText(envApiKey)) {
            return envApiKey.trim();
        }
        if ("OLLAMA".equalsIgnoreCase(provider.getProviderType())) {
            return "ollama";
        }
        throw new BusinessException(ErrorCode.BAD_REQUEST, "模型供应商未配置有效 API Key: " + provider.getName());
    }

    private String normalizeBaseUrl(String rawUrl) {
        String url = StringUtils.hasText(rawUrl) ? rawUrl.trim() : "https://api.deepseek.com";
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        if (url.endsWith("/v1")) {
            url = url.substring(0, url.length() - 3);
            while (url.endsWith("/")) {
                url = url.substring(0, url.length() - 1);
            }
        }
        return url;
    }

    private boolean isPreservedKeyInput(String apiKey) {
        if (!StringUtils.hasText(apiKey)) {
            return true;
        }
        String trimmed = apiKey.trim();
        return trimmed.contains("****") || trimmed.startsWith("ENV(");
    }

    private boolean hasValidEnvApiKey() {
        return StringUtils.hasText(envApiKey) && !PLACEHOLDER_KEY.equals(envApiKey.trim());
    }

    private LlmProvider toMaskedCopy(LlmProvider src) {
        LlmProvider copy = new LlmProvider();
        copy.setId(src.getId());
        copy.setProviderCode(src.getProviderCode());
        copy.setName(src.getName());
        copy.setProviderType(src.getProviderType());
        copy.setBaseUrl(src.getBaseUrl());
        if (StringUtils.hasText(src.getApiKey())) {
            copy.setApiKey(MaskingUtil.maskSecret(src.getApiKey()));
        } else if ("deepseek".equalsIgnoreCase(src.getProviderCode()) && hasValidEnvApiKey()) {
            copy.setApiKey(ENV_KEY_DISPLAY);
        } else {
            copy.setApiKey("");
        }
        copy.setChatModel(src.getChatModel());
        copy.setAvailableModels(src.getAvailableModels());
        copy.setIsDefault(src.getIsDefault());
        copy.setEnabled(src.getEnabled());
        copy.setRemark(src.getRemark());
        copy.setUpdatedBy(src.getUpdatedBy());
        copy.setCreatedAt(src.getCreatedAt());
        copy.setUpdatedAt(src.getUpdatedAt());
        return copy;
    }

    private LlmProvider toPublicCopy(LlmProvider src) {
        LlmProvider copy = new LlmProvider();
        copy.setId(src.getId());
        copy.setProviderCode(src.getProviderCode());
        copy.setName(src.getName());
        copy.setProviderType(src.getProviderType());
        copy.setApiKey(null);
        copy.setChatModel(src.getChatModel());
        copy.setAvailableModels(src.getAvailableModels());
        copy.setIsDefault(src.getIsDefault());
        return copy;
    }

    private void clearDefaultFlag() {
        providerMapper.update(null, new LambdaUpdateWrapper<LlmProvider>()
                .eq(LlmProvider::getIsDefault, true)
                .set(LlmProvider::getIsDefault, false)
                .set(LlmProvider::getUpdatedAt, LocalDateTime.now()));
    }
}
