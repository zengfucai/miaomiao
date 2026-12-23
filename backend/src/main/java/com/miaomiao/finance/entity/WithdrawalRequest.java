package com.miaomiao.finance.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class WithdrawalRequest {
    private Long id;
    private String withdrawalNo;
    private Long shopId;
    private String shopName;
    private BigDecimal amount;
    private String accountName;
    private String bankName;
    private String accountNo;
    private String status;
    private String rejectReason;
    private Long appliedBy;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String remark;
    private Boolean autoApproved;
    private String riskReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}