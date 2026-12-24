package com.miaomiao.order.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderSub {

    private Long id;
    private Long orderId;
    private String orderNo;
    private String subOrderNo;
    private Long shopId;
    private String shopName;
    private Long userId;
    private String status;
    private BigDecimal goodsAmount;
    private BigDecimal freightAmount;
    private BigDecimal payableAmount;
    private BigDecimal refundedAmount;
    private BigDecimal refundedFreightAmount;
    private BigDecimal couponAmount;
    private LocalDateTime shippedAt;
    private LocalDateTime completedAt;
    private String receiverName;
    private String receiverPhone;
    private String receiverRegion;
    private String receiverAddress;
    private String buyerRemark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 联表展示字段
    private String buyerName;
    private String mainStatus;
}