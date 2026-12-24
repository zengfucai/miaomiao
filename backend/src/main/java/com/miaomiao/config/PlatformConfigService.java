package com.miaomiao.config;

import com.miaomiao.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    private record ThresholdDef(String key, String group, String label, String unit, String type,
                                String min, String max, String defaultValue) {
    }

    private static final List<ThresholdDef> DEFS = List.of(
            new ThresholdDef(PRODUCT_AUTO_REVIEW_MIN_APPROVED, "商品与审核", "自动审核所需通过件数", "件", "INT", "0", "1000", "3"),
            new ThresholdDef(PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS, "商品与审核", "新商家观察期", "天", "INT", "0", "365", "7"),
            new ThresholdDef(PRODUCT_MANUAL_REVIEW_MAX_PRICE, "商品与审核", "高价人工复核线", "元", "DECIMAL", "0", "10000000", "2000"),
            new ThresholdDef(PRODUCT_HARD_MAX_PRICE, "商品与审核", "商品售价硬上限", "元", "DECIMAL", "0", "10000000", "20000"),
            new ThresholdDef(AFTERSALE_MERCHANT_TIMEOUT_HOURS, "售后时限", "商家未处理转平台", "小时", "INT", "1", "720", "48"),
            new ThresholdDef(AFTERSALE_PLATFORM_TIMEOUT_HOURS, "售后时限", "平台未裁决自动处理", "小时", "INT", "1", "720", "48"),
            new ThresholdDef(AFTERSALE_RETURN_TIMEOUT_HOURS, "售后时限", "退货寄出后商家处理", "小时", "INT", "1", "720", "48"),
            new ThresholdDef(AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, "售后时限", "买家待寄回关闭", "天", "INT", "1", "365", "7"),
            new ThresholdDef(AFTERSALE_AUTO_REFUND_LIMIT, "售后时限", "已发货小额仅退款自动通过上限", "元", "DECIMAL", "0", "1000000", "20"),
            new ThresholdDef(FINANCE_WITHDRAWAL_AUTO_APPROVE_LIMIT, "资金与提现", "老店默认账户自动通过上限", "元", "DECIMAL", "0", "1000000", "500"),
            new ThresholdDef(FINANCE_WITHDRAWAL_OLD_SHOP_DAYS, "资金与提现", "开店满多少天可自动通过", "天", "INT", "0", "3650", "30"),
            new ThresholdDef(FINANCE_AUTO_WITHDRAW_MIN, "资金与提现", "自动提现最低门槛", "元", "DECIMAL", "0", "1000000", "100"),
            new ThresholdDef(WALLET_LARGE_RECHARGE_THRESHOLD, "资金与提现", "大额充值双审线", "元", "DECIMAL", "0", "10000000", "500")
    );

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

    /**
     * 后台系统参数页可编辑的阈值清单。
     */
    public List<Map<String, Object>> editableThresholds() {
        return DEFS.stream().map(def -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", def.key());
            item.put("group", def.group());
            item.put("label", def.label());
            item.put("unit", def.unit());
            item.put("type", def.type());
            item.put("min", def.min());
            item.put("max", def.max());
            item.put("value", get(def.key(), def.defaultValue()));
            return item;
        }).toList();
    }

    /**
     * 只允许修改白名单中的业务阈值，保存后立即刷新缓存。
     */
    public List<Map<String, Object>> updateThresholds(Map<String, Object> body) {
        if (body == null || body.isEmpty()) throw new BusinessException("没有可更新的配置项");
        Map<String, String> changes = new LinkedHashMap<>();
        for (ThresholdDef def : DEFS) {
            if (!body.containsKey(def.key())) continue;
            Object rawValue = body.get(def.key());
            if (rawValue == null || String.valueOf(rawValue).isBlank()) {
                throw new BusinessException("「" + def.label() + "」不能为空");
            }
            BigDecimal value;
            try {
                value = new BigDecimal(String.valueOf(rawValue).trim());
            } catch (Exception e) {
                throw new BusinessException("「" + def.label() + "」必须是数字");
            }
            BigDecimal min = new BigDecimal(def.min());
            BigDecimal max = new BigDecimal(def.max());
            if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
                throw new BusinessException("「" + def.label() + "」需在 " + min.stripTrailingZeros().toPlainString()
                        + " ~ " + max.stripTrailingZeros().toPlainString() + " " + def.unit() + "之间");
            }
            if ("INT".equals(def.type()) && value.stripTrailingZeros().scale() > 0) {
                throw new BusinessException("「" + def.label() + "」必须是整数");
            }
            String normalized = "INT".equals(def.type())
                    ? String.valueOf(value.intValueExact())
                    : value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            if (!normalized.equals(get(def.key(), def.defaultValue()))) changes.put(def.key(), normalized);
        }
        if (changes.isEmpty()) throw new BusinessException("没有检测到修改");
        String manual = changes.getOrDefault(PRODUCT_MANUAL_REVIEW_MAX_PRICE,
                get(PRODUCT_MANUAL_REVIEW_MAX_PRICE, "2000"));
        String hard = changes.getOrDefault(PRODUCT_HARD_MAX_PRICE,
                get(PRODUCT_HARD_MAX_PRICE, "20000"));
        if (new BigDecimal(hard).compareTo(new BigDecimal(manual)) < 0) {
            throw new BusinessException("商品售价硬上限不能低于高价人工复核线");
        }
        changes.forEach((key, value) -> jdbcTemplate.update("""
                INSERT INTO system_config(config_key, config_value) VALUES(?, ?)
                ON DUPLICATE KEY UPDATE config_value = VALUES(config_value)
                """, key, value));
        refresh();
        return editableThresholds();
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
                            String.join(",", java.util.Collections.nCopies(DEFS.size(), "?")) + ")", keys().toArray());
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
        return DEFS.stream().map(ThresholdDef::key).toList();
    }
}
