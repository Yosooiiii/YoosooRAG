package com.yosoo.rag.module.monitor.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_query_log")
public class AiQueryLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String traceId;
    private Long userId;
    private String username;
    private Long deptId;
    private String roleCode;
    private String scene;
    private String question;
    private String answerPreview;
    private Integer matchedDocCount;
    private Integer aclFilteredCount;
    private Integer promptTokens;
    private Integer completionTokens;
    private Integer totalTokens;
    private Long costMs;
    private String feedback;
    private String status;
    private String errorMsg;
    private LocalDateTime createdAt;
}
