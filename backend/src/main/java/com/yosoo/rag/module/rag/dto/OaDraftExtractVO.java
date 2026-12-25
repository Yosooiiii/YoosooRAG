package com.yosoo.rag.module.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OaDraftExtractVO {

    private String bizType;
    private String title;
    private BigDecimal amount;
    private String city;
    private Integer days;
    private String leaveType;
    private String itemSpec;
    private String reason;
}
