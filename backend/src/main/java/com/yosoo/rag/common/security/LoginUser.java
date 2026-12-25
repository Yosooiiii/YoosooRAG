package com.yosoo.rag.common.security;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前登录用户上下文对象（同时服务于 OA 审批人与 RAG 检索权限隔离）
 */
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

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(roleCode);
    }
}
