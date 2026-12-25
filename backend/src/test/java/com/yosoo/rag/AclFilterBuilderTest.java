package com.yosoo.rag;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.entity.KbChunk;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.pipeline.AclFilterBuilder;
import com.yosoo.rag.module.rag.pipeline.TextChunker;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AclFilterBuilderTest {

    private final AclFilterBuilder builder = new AclFilterBuilder();
    private final TextChunker chunker = new TextChunker();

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

        KbChunk financeChunk = new KbChunk();
        financeChunk.setVisibility("DEPT");
        financeChunk.setDeptId(3L);
        assertFalse(builder.canAccessChunk(financeChunk, rdEmployee));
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

    @Test
    void textChunkerSplitsWithOverlapRespectingSentenceBoundaries() {
        assertTrue(chunker.split("   ", 100, 20).isEmpty());

        String text = "第1条 员工出差一线城市住宿费上限为600元/晚。"
                + "第2条 青岛与济南等新一线城市住宿费上限为500元/晚。"
                + "第3条 其他地级市住宿费上限为350元/晚，超标需附说明。"
                + "第4条 单笔报销超过5000元必须由计划财务部复核审批通过。";

        List<String> chunks = chunker.split(text, 60, 15);
        assertTrue(chunks.size() >= 2);
        assertTrue(chunks.getFirst().endsWith("。"));
        assertTrue(chunks.stream().allMatch(c -> !c.isBlank() && c.length() <= 60));
    }
}
