package com.miaomiao.wallet.dto;

import java.math.BigDecimal;

/** 充值审核批准请求：按实际到账金额入账；大额需超级管理员二次确认；单超管站点可用本人密码终审 */
public record ApproveRechargeRequest(BigDecimal approvedAmount, Boolean confirmLarge, String remark, String adminPassword) {
}