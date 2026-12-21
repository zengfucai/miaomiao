package com.miaomiao.inventory.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class InventoryReservation {

    private Long id;
    private Long skuId;
    private Integer quantity;
    private String refType;
    private Long refId;
    private String status;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}