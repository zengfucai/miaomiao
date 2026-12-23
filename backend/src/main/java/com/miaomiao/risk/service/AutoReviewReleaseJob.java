package com.miaomiao.risk.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 新商家观察期到期自动转全自动上架。
 * 条件：开店已满 7 天、已通过商品达到 3 件（虚拟商品 1 件）、近 7 天无高风险违规和未结售后。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutoReviewReleaseJob {

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(cron = "0 10 3 * * ?", zone = "Asia/Shanghai")
    public void run() {
        int updated = jdbcTemplate.update("""
                UPDATE shop s SET s.auto_review_enabled = 1, s.updated_at = NOW()
                WHERE s.auto_review_enabled = 0 AND s.status = 'OPEN'
                  AND s.observation_started_at IS NOT NULL
                  AND s.observation_started_at <= DATE_SUB(NOW(), INTERVAL 7 DAY)
                  AND ((SELECT COUNT(*) FROM product_spu p WHERE p.shop_id = s.id AND p.approved = 1) >= 3
                       OR (SELECT COUNT(*) FROM product_spu p WHERE p.shop_id = s.id AND p.approved = 1
                                 AND p.product_type = 'VIRTUAL') >= 1)
                  AND NOT EXISTS (SELECT 1 FROM merchant_violation v
                                  WHERE v.shop_id = s.id AND v.created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)
                                    AND v.level IN ('HIGH','CRITICAL'))
                  AND NOT EXISTS (SELECT 1 FROM aftersale a
                                  WHERE a.shop_id = s.id AND a.created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)
                                    AND a.status IN ('PENDING','WAIT_RETURN','RETURNED','PLATFORM'))
                """);
        if (updated > 0) {
            log.info("观察期自动转全自动上架：{} 家店铺", updated);
        }
    }
}
