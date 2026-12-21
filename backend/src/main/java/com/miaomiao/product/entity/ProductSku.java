package com.miaomiao.product.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ProductSku {

    private Long id;
    private Long spuId;
    private String skuCode;
    private String specJson;
    private BigDecimal price;
    private BigDecimal originalPrice;
    private String imageUrl;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 非表字段：库存
    private Integer stockAvailable;
    private Integer stockReserved;
    private Integer stockSold;
    private Integer stockFrozen;
}