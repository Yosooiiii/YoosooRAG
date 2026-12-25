package com.yosoo.rag.module.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_llm_provider")
public class LlmProvider {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String providerCode;
    private String name;
    private String providerType;
    private String baseUrl;
    private String apiKey;
    private String chatModel;
    private String availableModels;
    private Boolean isDefault;
    private Boolean enabled;
    private String remark;
    private String updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
