package com.miaomiao.merchant.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Merchant {

    private Long id;
    private Long userId;
    private String merchantName;
    private String merchantType;
    private String contactName;
    private String contactPhone;
    private String licenseNo;
    private String licenseImage;
    private String description;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}