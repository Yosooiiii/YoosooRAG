package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.module.system.dto.ConfigCreateRequest;
import com.yosoo.rag.module.system.entity.SysConfig;
import com.yosoo.rag.module.system.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SysConfigService {

    private static final String CONFIG_CACHE = "sys:config";

    private final SysConfigMapper configMapper;
    private final CacheManager cacheManager;

    public List<SysConfig> listAll() {
        return configMapper.selectList(new LambdaQueryWrapper<SysConfig>()
                .orderByAsc(SysConfig::getConfigGroup, SysConfig::getId));
    }

    @Cacheable(value = CONFIG_CACHE, key = "#key")
    public String getString(String key, String defaultValue) {
        SysConfig cfg = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        return (cfg != null && cfg.getConfigValue() != null) ? cfg.getConfigValue() : defaultValue;
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(getString(key, String.valueOf(defaultValue)).trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public double getDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(getString(key, String.valueOf(defaultValue)).trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CONFIG_CACHE, allEntries = true)
    public SysConfig createConfig(ConfigCreateRequest req, String operator) {
        String key = req.getConfigKey().trim();
        Long exists = configMapper.selectCount(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        if (exists != null && exists > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "参数键名已存在: " + key);
        }
        SysConfig cfg = new SysConfig();
        cfg.setConfigKey(key);
        cfg.setConfigValue(req.getConfigValue());
        cfg.setConfigGroup(StringUtils.hasText(req.getConfigGroup()) ? req.getConfigGroup().trim().toUpperCase() : "CUSTOM");
        cfg.setDescription(req.getDescription());
        cfg.setUpdatedBy(operator);
        cfg.setUpdatedAt(LocalDateTime.now());
        configMapper.insert(cfg);
        return cfg;
    }

    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CONFIG_CACHE, allEntries = true)
    public void deleteConfig(Long id) {
        SysConfig existing = configMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "系统参数不存在");
        }
        configMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(value = CONFIG_CACHE, allEntries = true)
    public void batchUpdate(Map<String, String> updates, String operator) {
        updates.forEach((key, val) -> {
            SysConfig existing = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
            if (existing != null) {
                existing.setConfigValue(val);
                existing.setUpdatedBy(operator);
                existing.setUpdatedAt(LocalDateTime.now());
                configMapper.updateById(existing);
            } else {
                SysConfig created = new SysConfig();
                created.setConfigKey(key);
                created.setConfigValue(val);
                created.setConfigGroup("CUSTOM");
                created.setUpdatedBy(operator);
                created.setUpdatedAt(LocalDateTime.now());
                configMapper.insert(created);
            }
        });
    }

    @CacheEvict(value = CONFIG_CACHE, allEntries = true)
    public void refreshCache() {
        Cache cache = cacheManager.getCache(CONFIG_CACHE);
        if (cache != null) {
            cache.clear();
        }
    }
}
