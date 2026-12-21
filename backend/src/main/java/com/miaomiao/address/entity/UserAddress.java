package com.miaomiao.address.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class UserAddress {

    private Long id;
    private Long userId;
    private String receiverName;
    private String phone;
    private String provinceCode;
    private String province;
    private String city;
    private String district;
    private String detail;
    private Boolean isDefault;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}