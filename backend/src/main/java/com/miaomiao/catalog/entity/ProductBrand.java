package com.miaomiao.catalog.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ProductBrand {

    private Long id;
    private String name;
    private String logoUrl;
    private String description;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}