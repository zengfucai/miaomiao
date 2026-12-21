package com.miaomiao.user.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SysRole {

    private Long id;
    private String code;
    private String name;
    private String scope;
    private String description;
    private LocalDateTime createdAt;
}