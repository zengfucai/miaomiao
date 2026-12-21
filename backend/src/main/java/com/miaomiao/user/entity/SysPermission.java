package com.miaomiao.user.entity;

import lombok.Data;

@Data
public class SysPermission {

    private Long id;
    private String code;
    private String name;
    private String module;
    private String scope;
}