package com.miaomiao.payment.service;

/**
 * 统一支付渠道接口。
 * 订单支付流程（锁单 → 校验 → 调用渠道扣款 → 支付成功收口）由 PaymentService 固定编排，
 * 后续接入微信/支付宝只需新增/替换 PayService 实现类，无需改动订单流程。
 */
public interface PayService {

    /** 渠道标识：WALLET / WECHAT / ALIPAY */
    String method();

    /** 执行扣款，成功返回渠道流水信息；失败抛出 BusinessException，整个支付事务回滚 */
    PayResult pay(PayContext context);

    record PayContext(Long userId, Long orderId, String orderNo, String paymentNo,
                      java.math.BigDecimal amount) {}

    record PayResult(String channelTxnNo, String remark) {}
}