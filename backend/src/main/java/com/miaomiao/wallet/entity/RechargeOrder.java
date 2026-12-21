package com.miaomiao.wallet.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 喵币充值单 */
@Data
public class RechargeOrder {
    private Long id;
    private String rechargeNo;
    private Long userId;
    private BigDecimal amount;
    /** 用户填写的实际转账金额 */
    private BigDecimal transferAmount;
    /** 用户填写的实际转账时间 */
    private LocalDateTime transferTime;
    /** 驳回原因（用户可见） */
    private String rejectReason;
    /** PENDING_TRANSFER / WAITING_REVIEW / APPROVED / REJECTED / CANCELLED */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime reviewedAt;
    private Long reviewer;

    // 管理端联表查询附加字段
    private String username;
    private String nickname;
}