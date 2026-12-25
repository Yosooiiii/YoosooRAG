package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_login_log")
public class SysLoginLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String traceId;
    private String username;
    private String clientIp;
    private String browser;
    private String os;
    private String status;
    private String message;
    private Long costMs;
    private LocalDateTime createdAt;
}
