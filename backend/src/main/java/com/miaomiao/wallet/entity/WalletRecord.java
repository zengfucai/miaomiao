package com.miaomiao.wallet.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 喵币流水 */
@Data
public class WalletRecord {
    private Long id;
    private Long userId;
    /** RECHARGE / CONSUME / REFUND */
    private String type;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private String relatedNo;
    private String remark;
    private LocalDateTime createdAt;
}