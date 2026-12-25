package com.miaomiao.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时执行幂等的轻量结构/权限升级，兼容已上线数据库。
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class PlatformUpgradeInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        addColumnIfMissing("recharge_order", "transfer_remark", "VARCHAR(120) NULL COMMENT '用户填写转账备注/流水号（全局唯一核销）'");
        addColumnIfMissing("recharge_order", "approved_amount", "DECIMAL(14,2) NULL COMMENT '管理员实际批准到账金额'");
        addColumnIfMissing("recharge_order", "review_remark", "VARCHAR(255) NULL COMMENT '审核备注'");
        addColumnIfMissing("recharge_order", "proof_image_url", "VARCHAR(500) NULL COMMENT '转账凭证图片地址'");
        addColumnIfMissing("recharge_order", "transfer_account", "VARCHAR(120) NULL COMMENT '付款账户/尾号'");
        addColumnIfMissing("recharge_order", "first_reviewer", "BIGINT NULL COMMENT '大额充值首审管理员'");
        addColumnIfMissing("recharge_order", "first_reviewed_at", "DATETIME NULL COMMENT '大额充值首审时间'");
        addColumnIfMissing("recharge_order", "first_approved_amount", "DECIMAL(14,2) NULL COMMENT '大额充值首审批准金额'");
        addColumnIfMissing("order_main", "delivery_method", "VARCHAR(30) NULL DEFAULT 'EXPRESS' COMMENT '配送方式'");
        addIndexIfMissing("recharge_order", "uk_recharge_transfer_remark",
                "CREATE UNIQUE INDEX uk_recharge_transfer_remark ON recharge_order(transfer_remark)");

        addColumnIfMissing("shop_staff", "extra_role_ids", "VARCHAR(255) NULL COMMENT '附加店铺角色ID，逗号分隔，支持一人多角色'");
        addColumnIfMissing("order_main", "invoice_title", "VARCHAR(150) NULL COMMENT '发票抬头'");
        addColumnIfMissing("order_item", "virtual_file_url", "VARCHAR(500) NULL COMMENT '下单时数字文件存储标识快照'");
        addColumnIfMissing("order_main", "invoice_tax_no", "VARCHAR(50) NULL COMMENT '税号'");
        addColumnIfMissing("order_main", "invoice_email", "VARCHAR(120) NULL COMMENT '发票接收邮箱'");
        addColumnIfMissing("order_main", "invoice_applied_at", "DATETIME NULL COMMENT '申请开票时间'");

        // ---- 自动审核 / 监管改造（2026-12） ----
        addColumnIfMissing("merchant_application", "shop_name", "VARCHAR(100) NULL COMMENT '入驻时一并提交的首店名称'");
        addColumnIfMissing("merchant_application", "shop_logo", "VARCHAR(500) NULL COMMENT '首店 Logo'");
        addColumnIfMissing("shop", "auto_review_enabled", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已转全自动上架'");
        addColumnIfMissing("shop", "observation_started_at", "DATETIME NULL COMMENT '新商家观察期开始时间'");
        addColumnIfMissing("shop", "listing_limit", "INT NULL COMMENT '违规限制的在售商品上限，NULL 为不限'");
        addColumnIfMissing("shop", "violation_count", "INT NOT NULL DEFAULT 0 COMMENT '累计违规次数'");
        addColumnIfMissing("shop", "qualification_expire_at", "DATETIME NULL COMMENT '资质到期时间'");
        // 建店改为自动开店：存量待审核店铺一次性转为 OPEN；已在营业/暂停/关闭的店铺不动
        int autoOpened = jdbc.update("""
                UPDATE shop SET status = 'OPEN', auto_review_enabled = 0,
                       observation_started_at = COALESCE(observation_started_at, NOW())
                WHERE status = 'PENDING'
                """);
        if (autoOpened > 0) {
            log.info("建店自动审核升级：已将 {} 家存量待审核店铺直接转为 OPEN", autoOpened);
        }
        addColumnIfMissing("product_spu", "stock_auto_off", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '因库存为0自动下架'");
        addColumnIfMissing("product_spu", "status_before_freeze", "VARCHAR(20) NULL COMMENT '冻结前状态，用于解冻恢复'");
        addColumnIfMissing("merchant_account", "payout_account_name", "VARCHAR(80) NULL COMMENT '默认收款户名'");
        addColumnIfMissing("merchant_account", "payout_bank_name", "VARCHAR(120) NULL COMMENT '默认收款开户行'");
        addColumnIfMissing("merchant_account", "payout_account_no", "VARCHAR(80) NULL COMMENT '默认收款账号'");
        addColumnIfMissing("withdrawal_request", "paid_at", "DATETIME NULL COMMENT '实际打款时间'");
        addColumnIfMissing("withdrawal_request", "payout_voucher", "VARCHAR(120) NULL COMMENT '打款凭证号/流水号'");
        addColumnIfMissing("product_spu", "membership_days", "INT NULL DEFAULT 30 COMMENT '会员权益有效天数'");
        addColumnIfMissing("order_sub", "refunded_freight_amount", "DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '已退运费金额'");
        addColumnIfMissing("aftersale", "freight_refund_amount", "DECIMAL(12,2) NOT NULL DEFAULT 0.00 COMMENT '本次退款中的运费金额'");

        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS membership_entitlement (
                  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                  user_id BIGINT NOT NULL,
                  shop_id BIGINT NOT NULL,
                  spu_id BIGINT NOT NULL,
                  order_id BIGINT NOT NULL,
                  order_item_id BIGINT NOT NULL,
                  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
                  started_at DATETIME NOT NULL,
                  expires_at DATETIME NOT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_member_item (order_item_id),
                  KEY idx_member_user (user_id, status, expires_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员权益开通与到期记录'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS file_download_token (
                  token VARCHAR(64) NOT NULL PRIMARY KEY,
                  user_id BIGINT NOT NULL,
                  order_id BIGINT NOT NULL,
                  order_item_id BIGINT NOT NULL,
                  storage_key VARCHAR(500) NOT NULL,
                  expires_at DATETIME NOT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_download_order (order_id, order_item_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='数字文件临时下载令牌'
                """);
        jdbc.execute("""
                INSERT IGNORE INTO system_config(config_key, config_value, description)
                VALUES('finance.gmv_include_freight', 'false', 'GMV 是否含运费：false=货款口径，true=含运费')
                """);
        // 运营阈值唯一来源：后台改 system_config 后 30 秒内生效；前端通过 /api/mall/platform-config 读取同一份口径
        jdbc.execute("""
                INSERT IGNORE INTO system_config(config_key, config_value, description) VALUES
                ('product.auto_review_min_approved', '3', '新商家实体商品转全自动前需人工通过的件数'),
                ('product.auto_review_observation_days', '7', '新商家观察期天数，观察期内实体商品人工复核'),
                ('product.manual_review_max_price', '2000', '超过该价格的商品拦截并转人工复核'),
                ('product.hard_max_price', '20000', '商品销售价平台硬上限'),
                ('aftersale.merchant_timeout_hours', '48', '商家售后超时转平台小时数'),
                ('aftersale.platform_timeout_hours', '48', '平台售后超时自动裁决小时数'),
                ('aftersale.return_timeout_hours', '48', '退货签收后商家超时自动退款小时数'),
                ('aftersale.wait_return_timeout_days', '7', '买家待寄回超时关闭天数'),
                ('aftersale.auto_refund_limit', '20', '已发货小额仅退款自动通过上限（元）'),
                ('finance.withdrawal_auto_approve_limit', '500', '老店默认账户单笔自动通过提现上限（元）'),
                ('finance.withdrawal_old_shop_days', '30', '开店满多少天后提现可走自动通过'),
                ('finance.auto_withdraw_min', '100', '商家自动提现最低门槛（元）'),
                ('wallet.large_recharge_threshold', '500', '大额充值首审+终审阈值（元）')
                """);
        addColumnIfMissing("merchant_account", "auto_withdraw_enabled", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '余额满额自动提现开关'");
        addColumnIfMissing("merchant_account", "auto_withdraw_threshold", "DECIMAL(14,2) NULL COMMENT '自动提现触发余额'");
        addColumnIfMissing("withdrawal_request", "auto_approved", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '系统自动通过'");
        addColumnIfMissing("withdrawal_request", "risk_reason", "VARCHAR(255) NULL COMMENT '需人工复核原因'");
        addColumnIfMissing("product_review", "hidden", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '敏感词自动隐藏'");
        addColumnIfMissing("chat_message", "hidden", "TINYINT(1) NOT NULL DEFAULT 0 COMMENT '敏感词自动隐藏'");
        addColumnIfMissing("product_review", "append_content", "VARCHAR(1000) NULL COMMENT '追评内容'");
        addColumnIfMissing("product_review", "append_images_json", "TEXT NULL COMMENT '追评图片'");
        addColumnIfMissing("product_review", "appended_at", "DATETIME NULL COMMENT '追评时间'");

        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS risk_exception (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  type VARCHAR(30) NOT NULL,
                  level VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
                  title VARCHAR(200) NOT NULL,
                  detail TEXT NULL,
                  target_type VARCHAR(30) NULL,
                  target_id BIGINT NULL,
                  shop_id BIGINT NULL,
                  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
                  action VARCHAR(30) NULL,
                  resolution VARCHAR(500) NULL,
                  handled_by BIGINT NULL,
                  handled_at DATETIME NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  KEY idx_risk_exception_status (status, created_at),
                  KEY idx_risk_exception_shop (shop_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统拦截与监管异常清单'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS merchant_violation (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  shop_id BIGINT NOT NULL,
                  type VARCHAR(40) NOT NULL,
                  target_type VARCHAR(30) NULL,
                  target_id BIGINT NULL,
                  reason VARCHAR(500) NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_violation_shop (shop_id, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家违规记录'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS merchant_appeal (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  shop_id BIGINT NOT NULL,
                  target_type VARCHAR(30) NOT NULL,
                  target_id BIGINT NULL,
                  reason VARCHAR(1000) NOT NULL,
                  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                  result VARCHAR(500) NULL,
                  handled_by BIGINT NULL,
                  handled_at DATETIME NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  KEY idx_appeal_shop (shop_id, created_at),
                  KEY idx_appeal_status (status)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家申诉'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS shop_status_log (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  shop_id BIGINT NOT NULL,
                  from_status VARCHAR(20) NULL,
                  to_status VARCHAR(20) NOT NULL,
                  reason VARCHAR(500) NULL,
                  operator_id BIGINT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_shop_status_log (shop_id, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店铺状态变更日志'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS product_revision (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  spu_id BIGINT NOT NULL,
                  shop_id BIGINT NOT NULL,
                  new_name VARCHAR(200) NULL,
                  new_subtitle VARCHAR(300) NULL,
                  new_main_image VARCHAR(500) NULL,
                  new_images TEXT NULL,
                  new_category_id BIGINT NULL,
                  new_brand_id BIGINT NULL,
                  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                  reason VARCHAR(500) NULL,
                  submitted_by BIGINT NULL,
                  reviewed_by BIGINT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  reviewed_at DATETIME NULL,
                  KEY idx_revision_spu (spu_id, status)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='已上架商品重要信息改版，旧版继续销售'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS product_report (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  target_type VARCHAR(20) NOT NULL,
                  target_id BIGINT NOT NULL,
                  shop_id BIGINT NULL,
                  user_id BIGINT NOT NULL,
                  reason VARCHAR(50) NOT NULL,
                  detail VARCHAR(1000) NULL,
                  evidence VARCHAR(1000) NULL,
                  risk_level VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
                  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  KEY idx_report_target (target_type, target_id),
                  KEY idx_report_status (status)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品/店铺举报'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS product_qa (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  spu_id BIGINT NOT NULL,
                  shop_id BIGINT NOT NULL,
                  user_id BIGINT NOT NULL,
                  question VARCHAR(500) NOT NULL,
                  answer VARCHAR(1000) NULL,
                  answered_by BIGINT NULL,
                  answered_at DATETIME NULL,
                  hidden TINYINT(1) NOT NULL DEFAULT 0,
                  answer_hidden TINYINT(1) NOT NULL DEFAULT 0,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  KEY idx_qa_spu (spu_id, hidden, created_at),
                  KEY idx_qa_shop (shop_id, created_at),
                  KEY idx_qa_user (user_id, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品问答'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS order_invoice (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  order_id BIGINT NOT NULL,
                  sub_order_id BIGINT NOT NULL,
                  shop_id BIGINT NOT NULL,
                  buyer_user_id BIGINT NOT NULL,
                  title VARCHAR(150) NOT NULL,
                  tax_no VARCHAR(50) NULL,
                  email VARCHAR(120) NULL,
                  amount DECIMAL(14,2) NOT NULL DEFAULT 0,
                  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                  invoice_no VARCHAR(80) NULL,
                  remark VARCHAR(255) NULL,
                  issued_by BIGINT NULL,
                  issued_at DATETIME NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_invoice_sub (sub_order_id),
                  KEY idx_invoice_shop (shop_id, status, created_at),
                  KEY idx_invoice_order (order_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单开票信息'
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS sensitive_word (
                  id BIGINT PRIMARY KEY AUTO_INCREMENT,
                  word VARCHAR(60) NOT NULL,
                  category VARCHAR(30) NOT NULL DEFAULT 'GENERAL',
                  enabled TINYINT(1) NOT NULL DEFAULT 1,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_sensitive_word (word)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='敏感词库'
                """);
        for (String[] w : new String[][]{
                {"违禁", "PROHIBITED"}, {"毒品", "PROHIBITED"}, {"冰毒", "PROHIBITED"}, {"海洛因", "PROHIBITED"},
                {"大麻", "PROHIBITED"}, {"枪支", "PROHIBITED"}, {"弹药", "PROHIBITED"}, {"炸药", "PROHIBITED"},
                {"雷管", "PROHIBITED"}, {"仿真枪", "PROHIBITED"}, {"管制刀具", "PROHIBITED"}, {"假币", "PROHIBITED"},
                {"假钞", "PROHIBITED"}, {"假证", "PROHIBITED"}, {"办证", "PROHIBITED"}, {"代开发票", "PROHIBITED"},
                {"赌博", "PROHIBITED"}, {"博彩", "PROHIBITED"}, {"洗钱", "PROHIBITED"}, {"诈骗", "PROHIBITED"},
                {"传销", "PROHIBITED"}, {"淫秽", "PROHIBITED"}, {"色情", "PROHIBITED"}, {"招嫖", "PROHIBITED"},
                {"卖淫", "PROHIBITED"}, {"裸聊", "PROHIBITED"}, {"迷药", "PROHIBITED"}, {"窃听器", "PROHIBITED"},
                {"黑客", "PROHIBITED"}, {"木马", "PROHIBITED"}, {"刷单", "PROHIBITED"}, {"代孕", "PROHIBITED"},
                {"器官买卖", "PROHIBITED"}, {"高利贷", "PROHIBITED"}, {"处方药", "RESTRICTED"}
        }) {
            jdbc.update("INSERT IGNORE INTO sensitive_word(word, category) VALUES(?, ?)", w[0], w[1]);
        }
        // 原商品机审写死的高风险经营词并入唯一词库，管理员可在后台停用/删除
        for (String w : new String[]{"药品", "处方", "医疗器械", "烟", "电子烟", "酒", "壮阳", "减肥药",
                "刀具", "高仿", "a货", "仿牌", "活体", "野生动物", "代币", "金融理财"}) {
            jdbc.update("INSERT IGNORE INTO sensitive_word(word, category) VALUES(?, 'PROHIBITED')", w);
        }

        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS user_notification_setting (
                  user_id BIGINT PRIMARY KEY,
                  order_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  promo_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  system_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户消息通知偏好'
                """);
        // 同一商家同名店铺唯一（幂等防重），若历史数据已有重复则跳过索引，避免启动失败
        Integer dup = jdbc.queryForObject("""
                SELECT COUNT(*) FROM (SELECT merchant_id, shop_name FROM shop GROUP BY merchant_id, shop_name HAVING COUNT(*) > 1) t
                """, Integer.class);
        if (dup == null || dup == 0) {
            addIndexIfMissing("shop", "uk_shop_merchant_name",
                    "CREATE UNIQUE INDEX uk_shop_merchant_name ON shop(merchant_id, shop_name)");
        }

        // 运营角色收敛为最小权限：不管理用户/角色/系统/财务/钱包/审计
        jdbc.update("""
                DELETE rp FROM sys_role_permission rp
                JOIN sys_role r ON r.id = rp.role_id AND r.code = 'PLATFORM_OPERATOR'
                JOIN sys_permission p ON p.id = rp.permission_id
                WHERE p.code IN ('admin:user:manage','admin:role:manage','admin:system:manage',
                                 'admin:wallet:adjust','admin:finance:manage','admin:audit:view')
                """);

        ensurePermission("admin:wallet:adjust", "喵币人工调整", "admin");
        ensurePermission("admin:order:manage", "后台订单状态管理", "admin");
        ensurePermission("admin:order:refund", "后台强制退款", "admin");
        grantPermission("SUPER_ADMIN", "admin:wallet:adjust");
        grantPermission("SUPER_ADMIN", "admin:order:manage");
        grantPermission("SUPER_ADMIN", "admin:order:refund");
        grantPermission("PLATFORM_OPERATOR", "admin:order:manage");
        grantPermission("PLATFORM_FINANCE", "admin:order:manage");

        // 权限矩阵：运营负责内容/营销/经营统计，不碰财务对账、系统运维；财务可做退款/结算/充值审核但不调钱包
        ensurePermission("admin:operation:manage", "运营中心管理", "admin");
        ensurePermission("admin:sensitive-word:manage", "敏感词管理", "admin");
        ensurePermission("admin:exception:manage", "异常清单与监管处置", "admin");
        grantPermission("SUPER_ADMIN", "admin:sensitive-word:manage");
        grantPermission("PLATFORM_OPERATOR", "admin:sensitive-word:manage");
        grantPermission("SUPER_ADMIN", "admin:exception:manage");
        ensurePermission("admin:chat:manage", "平台客服接待", "admin");
        try {
            jdbc.update("""
                    INSERT INTO coupon_template(name, type, shop_id, amount, min_amount, total_count, claimed_count,
                                               per_user_limit, start_at, end_at, status, description)
                    SELECT '新人专享券', 'NEW_USER', NULL, 10.00, 50.00, 10000, 0, 1, NOW(),
                           DATE_ADD(NOW(), INTERVAL 365 DAY), 'ACTIVE', '新用户首单可用，满 50 减 10'
                    FROM DUAL
                    WHERE NOT EXISTS (SELECT 1 FROM coupon_template WHERE type = 'NEW_USER' AND status = 'ACTIVE')
                    """);
        } catch (Exception ignored) { }
        grantPermission("SUPER_ADMIN", "admin:chat:manage");
        grantPermission("PLATFORM_OPERATOR", "admin:chat:manage");
        for (String role : new String[]{"ADMIN", "PLATFORM_OPERATOR", "PLATFORM_FINANCE"}) {
            grantPermission(role, "admin:exception:manage");
        }
        grantPermission("SUPER_ADMIN", "admin:operation:manage");
        grantPermission("PLATFORM_OPERATOR", "admin:operation:manage");
        grantPermission("PLATFORM_OPERATOR", "admin:overview:view");
        grantPermission("PLATFORM_FINANCE", "admin:order:refund");
        jdbc.update("""
                DELETE rp FROM sys_role_permission rp
                JOIN sys_role r ON r.id = rp.role_id AND r.code = 'PLATFORM_OPERATOR'
                JOIN sys_permission p ON p.id = rp.permission_id
                WHERE p.code IN ('admin:finance:manage','admin:wallet:adjust','admin:system:manage',
                                 'admin:audit:view','admin:user:manage','admin:role:manage','admin:order:refund')
                """);
        jdbc.update("""
                DELETE rp FROM sys_role_permission rp
                JOIN sys_role r ON r.id = rp.role_id AND r.code = 'PLATFORM_FINANCE'
                JOIN sys_permission p ON p.id = rp.permission_id
                WHERE p.code IN ('admin:wallet:adjust','admin:system:manage','admin:role:manage')
                """);

        // 清理测试命名店铺/商品与热搜测试词
        jdbc.update("""
                UPDATE shop SET status = 'CLOSED', updated_at = NOW()
                WHERE shop_name REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test' AND status <> 'CLOSED'
                """);
        jdbc.update("""
                UPDATE product_spu p JOIN shop s ON s.id = p.shop_id
                SET p.status = 'OFF_SALE', p.updated_at = NOW()
                WHERE (p.name REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test' OR s.status = 'CLOSED')
                  AND p.status NOT IN ('OFF_SALE')
                """);
        try {
            jdbc.update("DELETE FROM search_keyword_log WHERE keyword REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test'");
        } catch (Exception ignored) { }
        try {
            jdbc.update("UPDATE coupon_template SET status = 'PAUSED' WHERE name REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test' AND status <> 'PAUSED'");
        } catch (Exception ignored) { }
        // 历史空白资质申请不再进入审核队列：无资质图直接自动驳回并说明原因
        try {
            jdbc.update("""
                    UPDATE merchant_application
                    SET status = 'REJECTED', reject_reason = '资质照片缺失，系统自动驳回，请补齐后重新提交',
                        reviewed_by = 0, reviewed_at = NOW()
                    WHERE status = 'PENDING'
                      AND (license_image IS NULL OR TRIM(license_image) = '' OR license_image LIKE '%[object%')
                    """);
        } catch (Exception ignored) { }
        // 同名店铺去重后建立全局唯一索引，并同步店铺销量/评分展示数据
        try {
            jdbc.update("""
                    UPDATE shop s
                    JOIN (SELECT shop_name, MIN(id) AS keep_id FROM shop GROUP BY shop_name HAVING COUNT(*) > 1) d
                      ON s.shop_name = d.shop_name AND s.id <> d.keep_id
                    SET s.shop_name = CONCAT(s.shop_name, '（', s.id, '）')
                    """);
            addIndexIfMissing("shop", "uk_shop_name", "CREATE UNIQUE INDEX uk_shop_name ON shop(shop_name)");
        } catch (Exception e) {
            log.warn("店铺全局唯一索引初始化跳过：{}", e.getMessage());
        }
        // 店铺销量/评分不落冗余列：商城接口实时从 product_spu / product_review 聚合，避免与商品数据不一致
        try {
            jdbc.update("""
                    UPDATE product_spu p
                    SET p.sales_count = COALESCE((
                        SELECT SUM(oi.quantity - COALESCE(oi.refunded_quantity, 0))
                        FROM order_item oi
                        JOIN order_sub os ON os.id = oi.sub_order_id
                        JOIN order_main om ON om.id = os.order_id
                        WHERE oi.spu_id = p.id AND om.paid_at IS NOT NULL
                          AND os.status IN ('PAID','SHIPPED','COMPLETED')
                    ), 0)
                    """);
        } catch (Exception e) {
            log.warn("Backfill product sales count skipped: {}", e.getMessage());
        }
        addColumnIfMissing("product_revision", "old_snapshot", "LONGTEXT NULL COMMENT '提交改版时的旧版快照'");
        addColumnIfMissing("product_revision", "new_payload", "LONGTEXT NULL COMMENT '待生效的新版完整请求快照'");
    }

    private void addColumnIfMissing(String table, String column, String definition) {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        if (cnt == null || cnt == 0) {
            jdbc.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            log.info("已补充字段 {}.{}", table, column);
        }
    }

    private void addIndexIfMissing(String table, String index, String ddl) {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                Integer.class, table, index);
        if (cnt == null || cnt == 0) {
            jdbc.execute(ddl);
            log.info("已创建索引 {}.{}", table, index);
        }
    }

    private void ensurePermission(String code, String name, String module) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM sys_permission WHERE code = ?", Long.class, code);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO sys_permission(code, name, module, scope) VALUES(?, ?, ?, 'PLATFORM')",
                    code, name, module);
        }
    }

    private void grantPermission(String roleCode, String permissionCode) {
        List<Long> roleIds = jdbc.queryForList("SELECT id FROM sys_role WHERE code = ?", Long.class, roleCode);
        List<Long> permIds = jdbc.queryForList("SELECT id FROM sys_permission WHERE code = ?", Long.class, permissionCode);
        if (!roleIds.isEmpty() && !permIds.isEmpty()) {
            jdbc.update("INSERT IGNORE INTO sys_role_permission(role_id, permission_id) VALUES(?, ?)",
                    roleIds.get(0), permIds.get(0));
        }
    }
}