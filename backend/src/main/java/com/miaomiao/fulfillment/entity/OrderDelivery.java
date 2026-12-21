package com.miaomiao.fulfillment.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class OrderDelivery {
    private Long id;
    private String deliveryNo;
    private Long orderId;
    private Long subOrderId;
    private Long shopId;
    private String carrier;
    private String trackingNo;
    private String status;
    private String remark;
    private Long shippedBy;
    private LocalDateTime shippedAt;
    private LocalDateTime deliveredAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}