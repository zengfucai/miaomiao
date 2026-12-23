package com.miaomiao.shop.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ShopStaff {

    private Long id;
    private Long shopId;
    private Long userId;
    private Long roleId;
    /** 附加角色ID，英文逗号分隔，支持一人多角色 */
    private String extraRoleIds;
    private String title;
    private String status;
    private Long invitedBy;
    /** 最近一次邀请时间，用于计算 7 天确认有效期 */
    private LocalDateTime invitedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 关联展示字段
    private String username;
    private String nickname;
    private String roleCode;
    private String roleName;
    private String roleNames;
    private String shopName;
}