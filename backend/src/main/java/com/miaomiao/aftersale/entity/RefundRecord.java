package com.miaomiao.aftersale.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class RefundRecord {
    private Long id;
    private String refundNo;
    private Long afterSaleId;
    private Long orderId;
    private Long subOrderId;
    private Long userId;
    private BigDecimal amount;
    private String type;
    private String channel;
    private String status;
    private String operatorType;
    private Long operatorId;
    private String remark;
    private LocalDateTime createdAt;
}