package com.miaomiao.inventory.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时释放已过期的库存预占（每 60 秒一次），避免未支付订单长期占用可售库存。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryExpireJob {

    private final InventoryService inventoryService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void releaseExpiredReservations() {
        try {
            int count = inventoryService.releaseExpired();
            if (count > 0) {
                log.info("释放过期库存预占 {} 条", count);
            }
        } catch (Exception e) {
            log.warn("释放过期库存预占失败：{}", e.getMessage());
        }
    }
}