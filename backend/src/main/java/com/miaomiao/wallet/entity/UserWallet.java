package com.miaomiao.wallet.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 用户喵币钱包（user_id 即喵币账号） */
@Data
public class UserWallet {
    private Long userId;
    private BigDecimal balance;
    private Integer version;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}