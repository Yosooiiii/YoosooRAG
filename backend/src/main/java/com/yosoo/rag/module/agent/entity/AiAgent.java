package com.yosoo.rag.module.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_agent")
public class AiAgent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String agentCode;
    private String name;
    private String avatarColor;
    private String description;
    private String systemPrompt;
    private String modelName;
    private Double temperature;
    private Integer maxTokens;
    private Integer topK;
    private Double similarityThreshold;
    private Boolean enableRag;
    private Boolean strictRagOnly;
    private Boolean enablePiiMask;
    private String categoryIds;
    private String visibility;
    private Long deptId;
    private String welcomeMessage;
    private String starterPromptsJson;
    private Boolean enabled;
    private Boolean isDefault;
    private Integer usageCount;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
