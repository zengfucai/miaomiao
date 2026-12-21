package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class FinanceReconciliation {
    private Long id;
    private String reconNo;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    private BigDecimal paidAmount;
    private BigDecimal refundedAmount;
    private BigDecimal netCollected;
    private BigDecimal commissionAmount;
    private BigDecimal settlementTotal;
    private BigDecimal unsettledAmount;
    private BigDecimal settledAmount;
    private BigDecimal pendingSettlementAmount;
    private BigDecimal withdrawalAmount;
    private BigDecimal checkDiff;
    private String status;
    private String detailJson;
    private Long createdBy;
    private LocalDateTime createdAt;
}