package com.yosoo.rag.module.docstudio.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("doc_contract_template")
public class ContractTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String templateCode;
    private String name;
    private String category;
    private String description;
    private String pageSettingsJson;
    private String blocksJson;
    private String variablesJson;
    private Boolean isBuiltin;
    private Integer usageCount;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
