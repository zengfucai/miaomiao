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
    private String receiverName;
    private String receiverPhone;
    private String receiverRegion;
    private String receiverAddress;
    private String buyerRemark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}