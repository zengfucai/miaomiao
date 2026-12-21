package com.miaomiao.shipping.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class FreightTemplate {

    private Long id;
    private Long shopId;
    private String name;
    private String chargeType;
    private Boolean freeEnabled;
    private BigDecimal freeAmount;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private List<FreightRule> rules = new ArrayList<>();
}