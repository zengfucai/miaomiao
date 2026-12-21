package com.miaomiao.fulfillment.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 自动确认收货任务（每 60 秒一次）：已发货子订单超过 order.auto_confirm_days 天自动完成交易。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FulfillmentAutoConfirmJob {

    private final FulfillmentService fulfillmentService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 50_000)
    public void autoConfirm() {
        try {
            int count = fulfillmentService.autoConfirmDue();
            if (count > 0) {
                log.info("自动确认收货子订单 {} 笔", count);
            }
        } catch (Exception e) {
            log.warn("自动确认收货任务异常：{}", e.getMessage());
        }
    }
}