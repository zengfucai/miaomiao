package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class FundLedger {
    private Long id;
    private String ledgerNo;
    private Long shopId;
    private String type;
    private BigDecimal amount;
    private BigDecimal availableChange;
    private BigDecimal frozenChange;
    private BigDecimal availableAfter;
    private BigDecimal frozenAfter;
    private String bizType;
    private Long bizId;
    private String bizNo;
    private String operatorType;
    private Long operatorId;
    private String remark;
    private LocalDateTime createdAt;
}