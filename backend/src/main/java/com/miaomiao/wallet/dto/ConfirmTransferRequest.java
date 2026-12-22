package com.miaomiao.wallet.dto;

import java.math.BigDecimal;

/** 用户点击「我已转账」时填写的实际转账金额、时间与转账备注/流水号 */
public record ConfirmTransferRequest(BigDecimal transferAmount, String transferTime, String transferRemark,
                                        String transferAccount, String proofImageUrl) {
}