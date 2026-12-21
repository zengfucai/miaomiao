package com.miaomiao.order.service;

import com.miaomiao.order.entity.OrderMain;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 订单支付超时关闭任务（每 60 秒一次）：取消超时未支付的订单并释放库存预占。
 * 线下转账审核中的订单（PAYMENT_REVIEW）不会被此处关闭。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderExpireJob {

    private final OrderService orderService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    public void cancelExpiredOrders() {
        try {
            List<OrderMain> expired = orderService.findExpiredPendingOrders();
            int count = 0;
            for (OrderMain order : expired) {
                try {
                    if (orderService.cancelExpiredOrder(order.getId())) {
                        count++;
                    }
                } catch (Exception e) {
                    log.warn("关闭超时订单 {} 失败：{}", order.getOrderNo(), e.getMessage());
                }
            }
            if (count > 0) {
                log.info("自动关闭超时未支付订单 {} 笔", count);
            }
        } catch (Exception e) {
            log.warn("订单超时关闭任务异常：{}", e.getMessage());
        }
    }
}