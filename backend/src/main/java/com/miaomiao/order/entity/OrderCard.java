package com.miaomiao.order.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OrderCard {

    private Long id;
    private Long orderId;
    private Long subOrderId;
    private Long orderItemId;
    private Long skuId;
    private Long cardKeyId;
    private LocalDateTime createdAt;
}