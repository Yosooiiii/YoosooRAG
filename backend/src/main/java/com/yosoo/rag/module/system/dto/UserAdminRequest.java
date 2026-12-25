package com.yosoo.rag.module.system.dto;

import lombok.Data;

@Data
public class UserAdminRequest {

    private String username;
    private String password;
    private String nickname;
    private String email;
    private String phone;
    private Long deptId;
    private String roleCode;
    private Boolean enabled;
}
