package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.module.system.entity.SysConfig;
import com.yosoo.rag.module.system.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SysConfigService {

    private final SysConfigMapper configMapper;

    public List<SysConfig> listAll() {
        return configMapper.selectList(new LambdaQueryWrapper<SysConfig>().orderByAsc(SysConfig::getConfigGroup, SysConfig::getId));
    }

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
}
