package com.miaomiao.cardkey.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CardKey {

    private Long id;
    private Long spuId;
    private Long skuId;
    private String cardHash;
    private String cardContent;
    private String status;
    private String refType;
    private Long refId;
    private LocalDateTime usedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}