package com.yosoo.rag.module.rag.dto;

import lombok.Data;

@Data
public class DocUpdateRequest {

    private String title;
    private Long categoryId;
    private String visibility;
    private String securityLvl;
}
