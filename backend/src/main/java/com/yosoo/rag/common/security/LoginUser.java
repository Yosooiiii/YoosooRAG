package com.yosoo.rag.common.security;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser {

    private Long userId;
    private String username;
    private String nickname;
    private Long deptId;
    private String roleCode;
    private String tokenId;
    private Set<String> permissions;

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(roleCode);
    }
}
