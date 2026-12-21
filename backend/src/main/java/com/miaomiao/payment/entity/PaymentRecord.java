package com.miaomiao.payment.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class PaymentRecord {

    private Long id;
    private String paymentNo;
    private Long orderId;
    private String orderNo;
    private Long userId;
    private String method;
    private BigDecimal amount;
    private String status;
    private String channelTxnNo;
    private String payerName;
    private String remark;
    private LocalDateTime paidAt;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewRemark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // 管理端联表查询附加字段（非 payment_record 表列）
    private String orderStatus;
    private String buyerName;
}