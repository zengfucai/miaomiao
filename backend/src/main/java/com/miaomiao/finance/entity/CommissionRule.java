package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class CommissionRule {
    private Long id;
    private String name;
    private String scopeType;
    private Long scopeId;
    private BigDecimal rate;
    private Integer priority;
    private Boolean enabled;
    private String remark;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}