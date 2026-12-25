package com.yosoo.rag.module.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.dto.AiAgentRequest;
import com.yosoo.rag.module.agent.entity.AiAgent;
import com.yosoo.rag.module.agent.mapper.AiAgentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AiAgentService {

    private final AiAgentMapper agentMapper;

    public List<AiAgent> listAll(String keyword, Boolean enabled) {
        LambdaQueryWrapper<AiAgent> wrapper = new LambdaQueryWrapper<AiAgent>()
                .eq(enabled != null, AiAgent::getEnabled, enabled)
                .orderByDesc(AiAgent::getIsDefault, AiAgent::getUsageCount)
                .orderByAsc(AiAgent::getId);
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(AiAgent::getName, kw)
                    .or().like(AiAgent::getAgentCode, kw)
                    .or().like(AiAgent::getDescription, kw));
        }
        return agentMapper.selectList(wrapper);
    }

    public List<AiAgent> listAccessible(LoginUser user) {
        List<AiAgent> enabledAgents = agentMapper.selectList(new LambdaQueryWrapper<AiAgent>()
                .eq(AiAgent::getEnabled, true)
                .orderByDesc(AiAgent::getIsDefault, AiAgent::getUsageCount)
                .orderByAsc(AiAgent::getId));
        return enabledAgents.stream()
                .filter(agent -> canAccess(agent, user))
                .toList();
    }

    public AiAgent getById(Long id) {
        return id == null ? null : agentMapper.selectById(id);
    }

    public AiAgent resolveAgent(Long agentId, LoginUser user) {
        if (agentId != null) {
            AiAgent target = agentMapper.selectById(agentId);
            if (target != null && Boolean.TRUE.equals(target.getEnabled()) && canAccess(target, user)) {
                return target;
            }
        }
        return listAccessible(user).stream()
                .filter(a -> Boolean.TRUE.equals(a.getIsDefault()))
                .findFirst()
                .orElse(null);
    }

    @Transactional(rollbackFor = Exception.class)
    public AiAgent createAgent(AiAgentRequest req, LoginUser operator) {
        String code = StringUtils.hasText(req.getAgentCode())
                ? req.getAgentCode().trim()
                : "agent_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Long exists = agentMapper.selectCount(new LambdaQueryWrapper<AiAgent>().eq(AiAgent::getAgentCode, code));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "智能体编码已存在: " + code);
        }

        boolean isDefault = Boolean.TRUE.equals(req.getIsDefault());
        if (isDefault) {
            clearDefaultFlag();
        }

        LocalDateTime now = LocalDateTime.now();
        AiAgent agent = new AiAgent();
        agent.setAgentCode(code);
        agent.setName(req.getName().trim());
        agent.setAvatarColor(StringUtils.hasText(req.getAvatarColor()) ? req.getAvatarColor().trim() : "#0052d9");
        agent.setDescription(req.getDescription());
        agent.setSystemPrompt(req.getSystemPrompt().trim());
        agent.setModelName(StringUtils.hasText(req.getModelName()) ? req.getModelName().trim() : "deepseek-chat");
        agent.setTemperature(req.getTemperature() != null ? req.getTemperature() : 0.2);
        agent.setMaxTokens(req.getMaxTokens() != null && req.getMaxTokens() > 0 ? req.getMaxTokens() : 2048);
        agent.setTopK(req.getTopK() != null && req.getTopK() > 0 ? req.getTopK() : 4);
        agent.setSimilarityThreshold(req.getSimilarityThreshold() != null ? req.getSimilarityThreshold() : 0.15);
        agent.setEnableRag(req.getEnableRag() != null ? req.getEnableRag() : Boolean.TRUE);
        agent.setStrictRagOnly(req.getStrictRagOnly() != null ? req.getStrictRagOnly() : Boolean.FALSE);
        agent.setEnablePiiMask(req.getEnablePiiMask() != null ? req.getEnablePiiMask() : Boolean.TRUE);
        agent.setCategoryIds(req.getCategoryIds() != null ? req.getCategoryIds().trim() : "");
        agent.setVisibility(StringUtils.hasText(req.getVisibility()) ? req.getVisibility().trim().toUpperCase() : "PUBLIC");
        agent.setDeptId("DEPT".equals(agent.getVisibility()) ? req.getDeptId() : null);
        agent.setWelcomeMessage(req.getWelcomeMessage());
        agent.setStarterPromptsJson(req.getStarterPromptsJson());
        agent.setEnabled(isDefault ? Boolean.TRUE : (req.getEnabled() != null ? req.getEnabled() : Boolean.TRUE));
        agent.setIsDefault(isDefault);
        agent.setUsageCount(0);
        agent.setCreatedBy(operator != null ? operator.getUsername() : "system");
        agent.setCreatedAt(now);
        agent.setUpdatedAt(now);
        agentMapper.insert(agent);
        return agent;
    }

    @Transactional(rollbackFor = Exception.class)
    public AiAgent updateAgent(Long id, AiAgentRequest req, LoginUser operator) {
        AiAgent agent = agentMapper.selectById(id);
        if (agent == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "智能体不存在");
        }
        if (StringUtils.hasText(req.getAgentCode())) {
            String code = req.getAgentCode().trim();
            if (!code.equals(agent.getAgentCode())) {
                Long dup = agentMapper.selectCount(new LambdaQueryWrapper<AiAgent>()
                        .eq(AiAgent::getAgentCode, code)
                        .ne(AiAgent::getId, id));
                if (dup != null && dup > 0) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "智能体编码已存在: " + code);
                }
                agent.setAgentCode(code);
            }
        }

        if (Boolean.FALSE.equals(req.getEnabled()) && Boolean.TRUE.equals(agent.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能禁用默认智能体，请先切换其他智能体为默认");
        }

        agent.setName(req.getName().trim());
        if (StringUtils.hasText(req.getAvatarColor())) {
            agent.setAvatarColor(req.getAvatarColor().trim());
        }
        agent.setDescription(req.getDescription());
        agent.setSystemPrompt(req.getSystemPrompt().trim());
        if (StringUtils.hasText(req.getModelName())) {
            agent.setModelName(req.getModelName().trim());
        }
        if (req.getTemperature() != null) {
            agent.setTemperature(req.getTemperature());
        }
        if (req.getMaxTokens() != null && req.getMaxTokens() > 0) {
            agent.setMaxTokens(req.getMaxTokens());
        }
        if (req.getTopK() != null && req.getTopK() > 0) {
            agent.setTopK(req.getTopK());
        }
        if (req.getSimilarityThreshold() != null) {
            agent.setSimilarityThreshold(req.getSimilarityThreshold());
        }
        if (req.getEnableRag() != null) {
            agent.setEnableRag(req.getEnableRag());
        }
        if (req.getStrictRagOnly() != null) {
            agent.setStrictRagOnly(req.getStrictRagOnly());
        }
        if (req.getEnablePiiMask() != null) {
            agent.setEnablePiiMask(req.getEnablePiiMask());
        }
        if (req.getCategoryIds() != null) {
            agent.setCategoryIds(req.getCategoryIds().trim());
        }
        if (StringUtils.hasText(req.getVisibility())) {
            agent.setVisibility(req.getVisibility().trim().toUpperCase());
        }
        agent.setDeptId("DEPT".equals(agent.getVisibility()) ? req.getDeptId() : null);
        agent.setWelcomeMessage(req.getWelcomeMessage());
        agent.setStarterPromptsJson(req.getStarterPromptsJson());
        if (req.getEnabled() != null) {
            agent.setEnabled(req.getEnabled());
        }
        if (Boolean.TRUE.equals(req.getIsDefault())) {
            clearDefaultFlag();
            agent.setIsDefault(Boolean.TRUE);
            agent.setEnabled(Boolean.TRUE);
        }
        agent.setUpdatedAt(LocalDateTime.now());
        agentMapper.updateById(agent);
        return agent;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAgent(Long id) {
        AiAgent agent = agentMapper.selectById(id);
        if (agent == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "智能体不存在");
        }
        if (Boolean.TRUE.equals(agent.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "默认智能体不允许删除，请先将其他智能体设为默认");
        }
        agentMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public AiAgent toggleEnabled(Long id, boolean enabled) {
        AiAgent agent = agentMapper.selectById(id);
        if (agent == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "智能体不存在");
        }
        if (!enabled && Boolean.TRUE.equals(agent.getIsDefault())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能禁用默认智能体，请先切换其他智能体为默认");
        }
        agent.setEnabled(enabled);
        agent.setUpdatedAt(LocalDateTime.now());
        agentMapper.updateById(agent);
        return agent;
    }

    @Transactional(rollbackFor = Exception.class)
    public AiAgent setDefault(Long id) {
        AiAgent agent = agentMapper.selectById(id);
        if (agent == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "智能体不存在");
        }
        clearDefaultFlag();
        agent.setIsDefault(Boolean.TRUE);
        agent.setEnabled(Boolean.TRUE);
        agent.setUpdatedAt(LocalDateTime.now());
        agentMapper.updateById(agent);
        return agent;
    }

    public void incrementUsage(Long id) {
        if (id == null) {
            return;
        }
        agentMapper.update(null, new LambdaUpdateWrapper<AiAgent>()
                .eq(AiAgent::getId, id)
                .setSql("usage_count = COALESCE(usage_count, 0) + 1"));
    }

    public Set<Long> parseCategoryIds(String categoryIds) {
        if (!StringUtils.hasText(categoryIds)) {
            return Set.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : categoryIds.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    ids.add(Long.parseLong(trimmed));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return ids;
    }

    private boolean canAccess(AiAgent agent, LoginUser user) {
        if (user != null && user.isAdmin()) {
            return true;
        }
        String vis = agent.getVisibility();
        if (!StringUtils.hasText(vis) || "PUBLIC".equalsIgnoreCase(vis)) {
            return true;
        }
        return "DEPT".equalsIgnoreCase(vis)
                && user != null
                && agent.getDeptId() != null
                && agent.getDeptId().equals(user.getDeptId());
    }

    private void clearDefaultFlag() {
        agentMapper.update(null, new LambdaUpdateWrapper<AiAgent>()
                .eq(AiAgent::getIsDefault, true)
                .set(AiAgent::getIsDefault, false)
                .set(AiAgent::getUpdatedAt, LocalDateTime.now()));
    }
}
