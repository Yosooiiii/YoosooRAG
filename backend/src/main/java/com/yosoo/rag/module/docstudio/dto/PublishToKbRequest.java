package com.yosoo.rag.module.docstudio.dto;

import lombok.Data;

@Data
public class PublishToKbRequest {

    private Long categoryId;
    private String visibility;
    private String securityLvl;
}
