package com.miaomiao.shipping.entity;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class FreightRule {

    private Long id;
    private Long templateId;
    private String regionCodes;
    private Integer firstUnit;
    private BigDecimal firstPrice;
    private Integer additionalUnit;
    private BigDecimal additionalPrice;
    private Boolean freeEnabled;
    private Integer sort;
}