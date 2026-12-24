package com.miaomiao.order.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderItem {

    private Long id;
    private Long orderId;
    private Long subOrderId;
    private Long shopId;
    private Long spuId;
    private Long skuId;
    private String spuName;
    private String skuCode;
    private String specJson;
    private String imageUrl;
    private String productType;
    private String virtualDeliveryType;
    private String virtualFileUrl;
    private BigDecimal unitPrice;
    private Integer quantity;
    private BigDecimal totalAmount;
    private BigDecimal couponAmount;
    private Integer shippedQuantity;
    private Integer refundedQuantity;
    private BigDecimal refundedAmount;
    private LocalDateTime createdAt;
}