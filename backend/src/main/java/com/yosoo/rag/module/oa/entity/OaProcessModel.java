package com.yosoo.rag.module.oa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("oa_process_model")
public class OaProcessModel {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String modelKey;
    private String name;
    private String bizType;
    private String description;
    private String graphJson;
    private String bpmnXml;
    private Boolean deployed;
    private String deploymentId;
    private String processDefinitionId;
    private Integer version;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
