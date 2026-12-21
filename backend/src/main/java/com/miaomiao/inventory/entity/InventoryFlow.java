package com.miaomiao.inventory.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class InventoryFlow {

    private Long id;
    private Long skuId;
    private String type;
    private Integer deltaAvailable;
    private Integer deltaReserved;
    private Integer deltaSold;
    private Integer deltaFrozen;
    private Integer afterAvailable;
    private Integer afterReserved;
    private Integer afterSold;
    private Integer afterFrozen;
    private String refType;
    private Long refId;
    private String remark;
    private Long operatorId;
    private LocalDateTime createdAt;
}