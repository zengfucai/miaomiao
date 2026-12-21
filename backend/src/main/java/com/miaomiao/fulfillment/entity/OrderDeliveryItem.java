package com.miaomiao.fulfillment.entity;

import lombok.Data;

@Data
public class OrderDeliveryItem {
    private Long id;
    private Long deliveryId;
    private Long orderItemId;
    private Integer quantity;
}