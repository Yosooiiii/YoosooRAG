package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_online_session")
public class SysOnlineSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String tokenId;
    private Long userId;
    private String username;
    private String nickname;
    private String deptName;
    private String roleCode;
    private String clientIp;
    private String browser;
    private String os;
    private LocalDateTime loginTime;
    private LocalDateTime lastActiveAt;
    private LocalDateTime expireAt;
    private Boolean revoked;
}
