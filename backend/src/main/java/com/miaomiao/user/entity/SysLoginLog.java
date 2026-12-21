package com.miaomiao.user.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SysLoginLog {

    private Long id;
    private Long userId;
    private String username;
    private String ip;
    private String userAgent;
    private Boolean success;
    private String failReason;
    private LocalDateTime createdAt;
}