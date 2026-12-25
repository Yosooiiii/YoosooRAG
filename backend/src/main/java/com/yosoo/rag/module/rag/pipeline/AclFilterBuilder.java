package com.yosoo.rag.module.rag.pipeline;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.entity.KbChunk;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Component;

@Component
public class AclFilterBuilder {

    public Filter.Expression buildVectorFilter(LoginUser user) {
        return buildVectorFilter(user, null);
    }

    public Filter.Expression buildVectorFilter(LoginUser user, Long categoryId) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        boolean restricted = user != null && !user.isAdmin();

        if (!restricted && categoryId == null) {
            return null;
        }
        if (!restricted) {
            return b.eq("categoryId", categoryId).build();
        }
        FilterExpressionBuilder.Op aclOp = b.or(
                b.eq("visibility", "PUBLIC"),
                b.and(
                        b.eq("visibility", "DEPT"),
                        b.eq("deptId", user.getDeptId())
                )
        );
        if (categoryId != null) {
            return b.and(b.eq("categoryId", categoryId), aclOp).build();
        }
        return aclOp.build();
    }

    public boolean canAccess(KnowledgeDoc doc, LoginUser user) {
        if (doc == null || user == null) {
            return false;
        }
        return checkAccess(doc.getVisibility(), doc.getDeptId(), user);
    }

    public boolean canAccessChunk(KbChunk chunk, LoginUser user) {
        if (chunk == null || user == null) {
            return false;
        }
        return checkAccess(chunk.getVisibility(), chunk.getDeptId(), user);
    }

    private boolean checkAccess(String visibility, Long deptId, LoginUser user) {
        if (user.isAdmin()) {
            return true;
        }
        if ("PUBLIC".equalsIgnoreCase(visibility)) {
            return true;
        }
        return "DEPT".equalsIgnoreCase(visibility)
                && deptId != null
                && deptId.equals(user.getDeptId());
    }
}
