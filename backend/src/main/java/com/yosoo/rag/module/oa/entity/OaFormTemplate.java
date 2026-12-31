package com.yosoo.rag.module.oa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("oa_form_template")
public class OaFormTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String formCode;
    private String name;
    private String bizType;
    private String processKey;
    private String description;
    private String schemaJson;
    private Boolean enabled;
    private Integer version;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
