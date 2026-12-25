package com.yosoo.rag.module.monitor.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class OnlineSessionVO {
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
    private boolean current;
}
