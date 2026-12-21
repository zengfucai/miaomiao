package com.miaomiao.inventory.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SkuInventory {

    private Long skuId;
    private Integer available;
    private Integer reserved;
    private Integer sold;
    private Integer frozen;
    private LocalDateTime updatedAt;
}