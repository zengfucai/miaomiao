package com.miaomiao.fulfillment.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class OrderVirtualDelivery {
    private Long id;
    private Long orderId;
    private Long subOrderId;
    private Long orderItemId;
    private Long shopId;
    private String deliveryType;
    private String deliveryContent;
    private String status;
    private LocalDateTime deliveredAt;
    private LocalDateTime createdAt;
}