package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderCommission {
    private Long id;
    private Long orderId;
    private Long subOrderId;
    private Long shopId;
    private Long orderItemId;
    private Long spuId;
    private Long categoryId;
    private Long ruleId;
    private String ruleName;
    private BigDecimal rate;
    private BigDecimal baseAmount;
    private BigDecimal commissionAmount;
    private BigDecimal refundedBaseAmount;
    private BigDecimal refundedCommissionAmount;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}