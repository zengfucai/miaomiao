package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class MerchantAccount {
    private Long id;
    private Long shopId;
    private String shopName;
    private BigDecimal availableBalance;
    private BigDecimal frozenBalance;
    private BigDecimal totalIncome;
    private BigDecimal totalWithdrawn;
    private String payoutAccountName;
    private String payoutBankName;
    private String payoutAccountNo;
    private Boolean autoWithdrawEnabled;
    private BigDecimal autoWithdrawThreshold;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}