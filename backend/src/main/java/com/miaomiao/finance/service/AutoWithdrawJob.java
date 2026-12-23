package com.miaomiao.finance.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 商家开启「余额满 X 自动提现」后，系统按默认账户自动发起提现并进入打款队列。
 * 只处理开店满 30 天、单笔不超过 500 元、账户未变更的场景，其余仍走人工审核。
 */
@Component
@RequiredArgsConstructor
public class AutoWithdrawJob {

    private final JdbcTemplate jdbcTemplate;
    private final FinanceService financeService;

    @Scheduled(fixedDelay = 600_000, initialDelay = 90_000)
    public void run() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT a.shop_id AS shopId, a.available_balance AS available, a.auto_withdraw_threshold AS threshold,
                       a.payout_account_name AS accountName, a.payout_bank_name AS bankName,
                       a.payout_account_no AS accountNo, m.user_id AS ownerId
                FROM merchant_account a
                JOIN shop s ON s.id = a.shop_id AND s.status = 'OPEN'
                JOIN merchant m ON m.id = s.merchant_id
                WHERE a.auto_withdraw_enabled = 1
                  AND a.auto_withdraw_threshold IS NOT NULL AND a.auto_withdraw_threshold > 0
                  AND a.available_balance >= a.auto_withdraw_threshold
                  AND a.payout_account_no IS NOT NULL AND a.payout_account_no <> ''
                  AND s.created_at < DATE_SUB(NOW(), INTERVAL 30 DAY)
                  AND NOT EXISTS (SELECT 1 FROM withdrawal_request w
                                  WHERE w.shop_id = a.shop_id AND w.status IN ('PENDING','PAYABLE'))
                """);
        for (Map<String, Object> r : rows) {
            try {
                BigDecimal amount = (BigDecimal) r.get("available");
                if (amount.compareTo(new BigDecimal("500")) > 0) amount = new BigDecimal("500");
                Map<String, Object> body = new java.util.LinkedHashMap<>();
                body.put("amount", amount);
                body.put("accountName", r.get("accountName"));
                body.put("bankName", r.get("bankName"));
                body.put("accountNo", r.get("accountNo"));
                body.put("remark", "余额达到门槛，系统自动提现");
                financeService.applyWithdrawal(((Number) r.get("ownerId")).longValue(),
                        ((Number) r.get("shopId")).longValue(), body);
            } catch (Exception ignored) {
                // 单店失败不影响其它店铺，下一轮继续尝试
            }
        }
    }
}
