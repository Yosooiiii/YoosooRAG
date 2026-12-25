package com.yosoo.rag.common.security;

import org.springframework.stereotype.Service;

@Service("ss")
public class PermissionService {

    public boolean hasPerm(String perm) {
        LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
        if (user == null) {
            return false;
        }
        if (user.isAdmin()) {
            return true;
        }
        return perm != null && user.getPermissions() != null && user.getPermissions().contains(perm);
    }

    public boolean hasAnyPerm(String... perms) {
        LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
        if (user == null) {
            return false;
        }
        if (user.isAdmin()) {
            return true;
        }
        if (perms == null || user.getPermissions() == null) {
            return false;
        }
        for (String perm : perms) {
            if (perm != null && user.getPermissions().contains(perm)) {
                return true;
            }
        }
        return false;
    }
}
