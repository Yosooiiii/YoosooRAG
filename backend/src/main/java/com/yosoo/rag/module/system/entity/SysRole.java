package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_role")
public class SysRole {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String roleName;
    private String roleCode;
    private String dataScope;
    private Integer sortOrder;
    private Boolean enabled;
    private Boolean isSystem;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
