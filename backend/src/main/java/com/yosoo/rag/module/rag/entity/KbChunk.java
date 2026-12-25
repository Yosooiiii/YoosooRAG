package com.yosoo.rag.module.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("kb_chunk")
public class KbChunk {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long docId;
    private Long categoryId;
    private Long deptId;
    private String visibility;
    private Integer chunkIndex;
    private String content;
    private Integer charCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
