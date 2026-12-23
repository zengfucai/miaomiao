package com.miaomiao.catalog.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class ProductCategory {

    private Long id;
    private Long parentId;
    private String name;
    private Integer level;
    private Integer sort;
    private String icon;
    private BigDecimal commissionRate;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private List<ProductCategory> children = new ArrayList<>();
    private Long productCount;
}