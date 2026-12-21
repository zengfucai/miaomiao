package com.miaomiao.cart.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class CartItem {

    private Long id;
    private Long userId;
    private Long shopId;
    private Long spuId;
    private Long skuId;
    private Integer quantity;
    private Boolean checked;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 联表展示字段
    private String shopName;
    private String shopStatus;
    private String spuName;
    private String subtitle;
    private String mainImage;
    private String productType;
    private String virtualDeliveryType;
    private Long freightTemplateId;
    private Integer weightGrams;
    private String spuStatus;
    private String skuCode;
    private String specJson;
    private BigDecimal price;
    private BigDecimal originalPrice;
    private String skuImage;
    private String skuStatus;
    private Integer available;
}