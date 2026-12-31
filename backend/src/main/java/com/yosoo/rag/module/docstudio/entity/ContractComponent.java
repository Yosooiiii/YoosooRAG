package com.yosoo.rag.module.docstudio.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("doc_contract_component")
public class ContractComponent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String componentCode;
    private String name;
    private String category;
    private String icon;
    private String description;
    private String blocksJson;
    private Boolean isBuiltin;
    private Integer usageCount;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
