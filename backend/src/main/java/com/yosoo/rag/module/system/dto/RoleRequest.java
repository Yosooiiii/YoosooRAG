package com.yosoo.rag.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RoleRequest {

    @NotBlank(message = "角色名称不能为空")
    private String roleName;

    private String roleCode;
    private String dataScope;
    private Integer sortOrder;
    private Boolean enabled;
    private String remark;
}
