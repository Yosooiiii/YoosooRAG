package com.yosoo.rag.module.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysAuditLogMapper extends BaseMapper<SysAuditLog> {
}
