package com.yosoo.rag.module.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("rag_prompt_template")
public class RagPromptTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String category;
    private String description;
    private String promptTemplate;
    private Boolean isSystem;
    private Integer usageCount;
    private Long creatorId;
    private LocalDateTime createdAt;
}
