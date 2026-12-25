package com.yosoo.rag;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.pipeline.AclFilterBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证企业级 RAG 核心不变量：ACL 部门与密级权限隔离
 */
class AclFilterBuilderTest {

    private final AclFilterBuilder builder = new AclFilterBuilder();

    @Test
    void employeeCannotAccessOtherDeptConfidentialDoc() {
        LoginUser rdEmployee = LoginUser.builder()
                .userId(4L).username("employee").deptId(2L).roleCode("EMPLOYEE").build();

        KnowledgeDoc publicDoc = new KnowledgeDoc();
        publicDoc.setVisibility("PUBLIC");
        publicDoc.setDeptId(3L);

        KnowledgeDoc financeDeptDoc = new KnowledgeDoc();
        financeDeptDoc.setVisibility("DEPT");
        financeDeptDoc.setDeptId(3L);

        KnowledgeDoc rdDeptDoc = new KnowledgeDoc();
        rdDeptDoc.setVisibility("DEPT");
        rdDeptDoc.setDeptId(2L);

        assertTrue(builder.canAccess(publicDoc, rdEmployee));
        assertFalse(builder.canAccess(financeDeptDoc, rdEmployee));
        assertTrue(builder.canAccess(rdDeptDoc, rdEmployee));
        assertNotNull(builder.buildVectorFilter(rdEmployee));
    }

    @Test
    void adminCanAccessAllDocumentsWithoutFilter() {
        LoginUser admin = LoginUser.builder()
                .userId(1L).username("admin").deptId(1L).roleCode("ADMIN").build();

        KnowledgeDoc financeDeptDoc = new KnowledgeDoc();
        financeDeptDoc.setVisibility("DEPT");
        financeDeptDoc.setDeptId(3L);

        assertTrue(builder.canAccess(financeDeptDoc, admin));
        assertNull(builder.buildVectorFilter(admin));
    }
}
