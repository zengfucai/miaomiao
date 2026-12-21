package com.miaomiao.wallet.dto;

import java.math.BigDecimal;

/** 用户点击「我已转账」时填写的实际转账金额与时间 */
public record ConfirmTransferRequest(BigDecimal transferAmount, String transferTime) {
}