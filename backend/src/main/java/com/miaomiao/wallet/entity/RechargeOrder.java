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
    /** 用户填写的转账备注/流水号（全局唯一核销） */
    private String transferRemark;
    /** 管理员实际批准到账金额 */
    private BigDecimal approvedAmount;
    /** 转账凭证图片 */
    private String proofImageUrl;
    /** 付款账户/尾号 */
    private String transferAccount;
    /** 大额充值首审管理员与首审时间（双人复核） */
    private Long firstReviewer;
    private LocalDateTime firstReviewedAt;
    /** 大额首审批准金额，终审不得擅自变更 */
    private BigDecimal firstApprovedAmount;
    /** 审核备注 */
    private String reviewRemark;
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