package com.miaomiao.payment.service;

import com.miaomiao.common.BusinessException;
import org.springframework.stereotype.Service;

/**
 * 微信支付：暂未接入第三方支付 API。
 * 后续接入时在此实现下单/扣款，仅需返回 PayResult，无需改动订单流程。
 */
@Service
public class WechatPayService implements PayService {

    @Override
    public String method() {
        return "WECHAT";
    }

    @Override
    public PayResult pay(PayContext context) {
        throw new BusinessException("该支付方式暂未开放，请选择喵币支付");
    }
}