package com.miaomiao.shop.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Shop {

    private Long id;
    private Long merchantId;
    private String merchantName;
    private String shopName;
    private String logoUrl;
    private String bannerUrl;
    private String announcement;
    private String description;
    private String shopType;
    private String status;
    private String rejectReason;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private Boolean autoReviewEnabled;
    private LocalDateTime observationStartedAt;
    private Long listingLimit;
    private Integer violationCount;
    private LocalDateTime qualificationExpireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 幂等创建复用标记（非数据库字段） */
    private Boolean reused;
}