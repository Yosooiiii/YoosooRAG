package com.yosoo.rag.module.rag.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class DocUpdateRequest {

    private String title;
    private Long categoryId;
    private String visibility;
    private String securityLvl;
    private String version;
    private String effectiveStatus;
    private LocalDate effectiveDate;
    private LocalDate expiryDate;
}
