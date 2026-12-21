package com.miaomiao.payment.service;

import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 喵币支付（正式实现）：1 喵币 = 1 元，从用户钱包余额扣款并写消费流水。
 * 扣款幂等/防并发由 PaymentService 锁订单 + WalletService 锁钱包行保证。
 */
@Service
@RequiredArgsConstructor
public class WalletPayService implements PayService {

    private final WalletService walletService;

    @Override
    public String method() {
        return "WALLET";
    }

    @Override
    public PayResult pay(PayContext ctx) {
        BigDecimal amount = ctx.amount();
        walletService.consume(ctx.userId(), amount, ctx.orderNo(),
                "订单支付：" + ctx.orderNo());
        return new PayResult("WALLET-" + ctx.paymentNo(), "喵币支付");
    }
}