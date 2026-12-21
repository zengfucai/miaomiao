package com.miaomiao.order.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OrderStatusLog {

    private Long id;
    private Long orderId;
    private Long subOrderId;
    private String fromStatus;
    private String toStatus;
    private String operatorType;
    private Long operatorId;
    private String remark;
    private LocalDateTime createdAt;
}