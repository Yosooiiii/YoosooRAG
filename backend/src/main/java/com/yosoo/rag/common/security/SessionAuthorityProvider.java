package com.yosoo.rag.common.security;

import java.util.Set;

public interface SessionAuthorityProvider {

    boolean isTokenRevoked(String tokenId);

    Set<String> loadPermissions(String roleCode);

    void touchSession(String tokenId);
}
