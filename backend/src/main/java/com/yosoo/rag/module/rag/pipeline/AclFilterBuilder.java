package com.yosoo.rag.module.rag.pipeline;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Component;

/**
 * 企业级 RAG 核心：检索层 ACL 元数据权限过滤器
 * <p>
 * 设计思想（面试核心考点）：
 * 不能依赖大模型 Prompt "嘴上保密"，必须在向量数据库检索阶段通过 Metadata Filter 物理过滤：
 * - ADMIN：可检索全部知识库文档
 * - 非管理员：仅允许检索 visibility == 'PUBLIC' 或 (visibility == 'DEPT' && deptId == 当前用户部门ID)
 */
@Component
public class AclFilterBuilder {

    public Filter.Expression buildVectorFilter(LoginUser user) {
        if (user == null || user.isAdmin()) {
            return null;
        }
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        return b.or(
                b.eq("visibility", "PUBLIC"),
                b.and(
                        b.eq("visibility", "DEPT"),
                        b.eq("deptId", user.getDeptId())
                )
        ).build();
    }

    public boolean canAccess(KnowledgeDoc doc, LoginUser user) {
        if (user.isAdmin()) {
            return true;
        }
        if ("PUBLIC".equalsIgnoreCase(doc.getVisibility())) {
            return true;
        }
        return "DEPT".equalsIgnoreCase(doc.getVisibility())
                && doc.getDeptId() != null
                && doc.getDeptId().equals(user.getDeptId());
    }
}
