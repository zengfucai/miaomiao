package com.miaomiao.config;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台运营阈值统一配置。数据库 system_config 是唯一来源，代码只保留缺省兜底值。
 * 前后端通过 /api/mall/platform-config 读取同一份口径，避免页面文案与后端判定漂移。
 */
@Service
@RequiredArgsConstructor
public class PlatformConfigService {

    public static final String PRODUCT_AUTO_REVIEW_MIN_APPROVED = "product.auto_review_min_approved";
    public static final String PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS = "product.auto_review_observation_days";
    public static final String PRODUCT_MANUAL_REVIEW_MAX_PRICE = "product.manual_review_max_price";
    public static final String PRODUCT_HARD_MAX_PRICE = "product.hard_max_price";
    public static final String AFTERSALE_MERCHANT_TIMEOUT_HOURS = "aftersale.merchant_timeout_hours";
    public static final String AFTERSALE_PLATFORM_TIMEOUT_HOURS = "aftersale.platform_timeout_hours";
    public static final String AFTERSALE_RETURN_TIMEOUT_HOURS = "aftersale.return_timeout_hours";
    public static final String AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS = "aftersale.wait_return_timeout_days";
    public static final String AFTERSALE_AUTO_REFUND_LIMIT = "aftersale.auto_refund_limit";
    public static final String FINANCE_WITHDRAWAL_AUTO_APPROVE_LIMIT = "finance.withdrawal_auto_approve_limit";
    public static final String FINANCE_WITHDRAWAL_OLD_SHOP_DAYS = "finance.withdrawal_old_shop_days";
    public static final String FINANCE_AUTO_WITHDRAW_MIN = "finance.auto_withdraw_min";
    public static final String WALLET_LARGE_RECHARGE_THRESHOLD = "wallet.large_recharge_threshold";

    private static final long CACHE_TTL_MS = 30_000L;

    private final JdbcTemplate jdbcTemplate;
    private volatile Map<String, String> cache = Map.of();
    private volatile long loadedAt = 0L;

    public String get(String key, String defaultValue) {
        String value = config().get(key);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultValue)));
        } catch (Exception ignored) {
            return defaultValue;
        }
    }

    public long getLong(String key, long defaultValue) {
        try {
            return Long.parseLong(get(key, String.valueOf(defaultValue)));
        } catch (Exception ignored) {
            return defaultValue;
        }
    }

    public BigDecimal getDecimal(String key, String defaultValue) {
        try {
            return new BigDecimal(get(key, defaultValue));
        } catch (Exception ignored) {
            return new BigDecimal(defaultValue);
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String value = get(key, String.valueOf(defaultValue));
        return "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
    }

    /**
     * 对外只暴露业务阈值，不返回数据库连接、密钥等内部配置。
     */
    public Map<String, Object> publicThresholds() {
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("autoReviewMinApproved", getInt(PRODUCT_AUTO_REVIEW_MIN_APPROVED, 3));
        product.put("autoReviewObservationDays", getInt(PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS, 7));
        product.put("manualReviewMaxPrice", getDecimal(PRODUCT_MANUAL_REVIEW_MAX_PRICE, "2000"));
        product.put("hardMaxPrice", getDecimal(PRODUCT_HARD_MAX_PRICE, "20000"));

        Map<String, Object> aftersale = new LinkedHashMap<>();
        aftersale.put("merchantTimeoutHours", getInt(AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48));
        aftersale.put("platformTimeoutHours", getInt(AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48));
        aftersale.put("returnTimeoutHours", getInt(AFTERSALE_RETURN_TIMEOUT_HOURS, 48));
        aftersale.put("waitReturnTimeoutDays", getInt(AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, 7));
        aftersale.put("autoRefundLimit", getDecimal(AFTERSALE_AUTO_REFUND_LIMIT, "20"));

        Map<String, Object> finance = new LinkedHashMap<>();
        finance.put("withdrawalAutoApproveLimit", getDecimal(FINANCE_WITHDRAWAL_AUTO_APPROVE_LIMIT, "500"));
        finance.put("withdrawalOldShopDays", getInt(FINANCE_WITHDRAWAL_OLD_SHOP_DAYS, 30));
        finance.put("autoWithdrawMin", getDecimal(FINANCE_AUTO_WITHDRAW_MIN, "100"));

        Map<String, Object> wallet = new LinkedHashMap<>();
        wallet.put("largeRechargeThreshold", getDecimal(WALLET_LARGE_RECHARGE_THRESHOLD, "500"));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("product", product);
        data.put("aftersale", aftersale);
        data.put("finance", finance);
        data.put("wallet", wallet);
        return data;
    }

    public void refresh() {
        loadedAt = 0L;
    }

    private Map<String, String> config() {
        long now = System.currentTimeMillis();
        if (now - loadedAt < CACHE_TTL_MS && !cache.isEmpty()) {
            return cache;
        }
        Map<String, String> loaded = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT config_key, config_value FROM system_config WHERE config_key IN (" +
                            String.join(",", java.util.Collections.nCopies(13, "?")) + ")", keys().toArray());
            for (Map<String, Object> row : rows) {
                loaded.put(String.valueOf(row.get("config_key")), String.valueOf(row.get("config_value")));
            }
        } catch (Exception ignored) {
            loaded = Map.of();
        }
        cache = loaded;
        loadedAt = now;
        return cache;
    }

    private List<String> keys() {
        return List.of(PRODUCT_AUTO_REVIEW_MIN_APPROVED, PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS,
                PRODUCT_MANUAL_REVIEW_MAX_PRICE, PRODUCT_HARD_MAX_PRICE,
                AFTERSALE_MERCHANT_TIMEOUT_HOURS, AFTERSALE_PLATFORM_TIMEOUT_HOURS,
                AFTERSALE_RETURN_TIMEOUT_HOURS, AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS,
                AFTERSALE_AUTO_REFUND_LIMIT, FINANCE_WITHDRAWAL_AUTO_APPROVE_LIMIT,
                FINANCE_WITHDRAWAL_OLD_SHOP_DAYS, FINANCE_AUTO_WITHDRAW_MIN,
                WALLET_LARGE_RECHARGE_THRESHOLD);
    }
}
