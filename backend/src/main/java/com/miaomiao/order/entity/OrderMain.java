package com.miaomiao.order.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OrderMain {

    private Long id;
    private String orderNo;
    private Long userId;
    private String status;
    private BigDecimal goodsAmount;
    private BigDecimal freightAmount;
    private BigDecimal payableAmount;
    private BigDecimal paidAmount;
    private BigDecimal refundedAmount;
    private String paymentMethod;
    private String receiverName;
    private String receiverPhone;
    private String receiverProvinceCode;
    private String receiverRegion;
    private String receiverAddress;
    private String buyerRemark;
    private String deliveryMethod;
    private String invoiceTitle;
    private String invoiceTaxNo;
    private String invoiceEmail;
    private LocalDateTime payTimeoutAt;
    private LocalDateTime paidAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}