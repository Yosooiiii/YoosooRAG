package com.yosoo.rag.module.docstudio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class DraftReviseRequest {

    private Long draftId;
    private String title;
    private String docType;
    private String currentContent;

    @NotBlank(message = "修改需求不能为空")
    private String instruction;

    private List<RevisionTurn> history;

    @Data
    public static class RevisionTurn {
        private String instruction;
        private String summary;
    }
}
