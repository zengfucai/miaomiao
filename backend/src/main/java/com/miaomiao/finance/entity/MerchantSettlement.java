package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MerchantSettlement {
    private Long id;
    private String settlementNo;
    private Long orderId;
    private String orderNo;
    private Long subOrderId;
    private String subOrderNo;
    private Long shopId;
    private String shopName;
    private BigDecimal goodsAmount;
    private BigDecimal freightAmount;
    private BigDecimal refundedAmount;
    private BigDecimal commissionAmount;
    private BigDecimal settleAmount;
    private String status;
    private LocalDateTime settledAt;
    private Long settledBy;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}