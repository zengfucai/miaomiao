package com.miaomiao.shop.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ShopStaff {

    private Long id;
    private Long shopId;
    private Long userId;
    private Long roleId;
    private String title;
    private String status;
    private Long invitedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 关联展示字段
    private String username;
    private String nickname;
    private String roleCode;
    private String roleName;
}