package com.yosoo.rag.module.system.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeptTreeVO {

    private Long id;
    private Long parentId;
    private String deptName;
    private String deptCode;
    private String leaderName;
    private Integer sortOrder;
    private long userCount;
    @Builder.Default
    private List<DeptTreeVO> children = new ArrayList<>();
}
