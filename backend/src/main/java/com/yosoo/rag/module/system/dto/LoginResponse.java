package com.yosoo.rag.module.system.dto;

import lombok.Builder;
import lombok.Data;

import java.util.Set;

@Data
@Builder
public class LoginResponse {

    private String token;
    private Long userId;
    private String username;
    private String nickname;
    private String email;
    private String phone;
    private Long deptId;
    private String deptName;
    private String roleCode;
    private Set<String> permissions;
}
