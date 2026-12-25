package com.yosoo.rag.module.system.dto;

import lombok.Data;

import java.util.List;

@Data
public class RoleMenuAssignRequest {

    private List<Long> menuIds;
    private String dataScope;
}
