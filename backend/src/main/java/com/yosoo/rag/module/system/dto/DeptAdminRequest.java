package com.yosoo.rag.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DeptAdminRequest {

    private Long parentId;

    @NotBlank(message = "部门名称不能为空")
    private String deptName;

    private String deptCode;
    private String leaderName;
    private Integer sortOrder;
}
