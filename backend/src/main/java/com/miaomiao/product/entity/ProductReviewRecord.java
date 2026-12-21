package com.miaomiao.product.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ProductReviewRecord {

    private Long id;
    private Long spuId;
    private String action;
    private Long operatorId;
    private String operatorName;
    private String reason;
    private LocalDateTime createdAt;
}