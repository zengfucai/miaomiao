package com.miaomiao.merchant.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MerchantApplication {

    private Long id;
    private Long userId;
    private String applicantUsername;
    private String merchantName;
    private String merchantType;
    private String contactName;
    private String contactPhone;
    private String licenseNo;
    private String licenseImage;
    private String description;
    private String shopName;
    private String shopLogo;
    private String status;
    private String rejectReason;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}