-- =====================================================================
-- 喵喵购物 V7：阶段 7 运营一期（优惠券/评价/通知/营销活动/首页配置）
-- =====================================================================

CREATE TABLE IF NOT EXISTS coupon_template (
    id             BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name           VARCHAR(80)   NOT NULL,
    type           VARCHAR(20)   NOT NULL DEFAULT 'PLATFORM' COMMENT 'PLATFORM-平台券 SHOP-店铺券',
    shop_id        BIGINT        NULL,
    amount         DECIMAL(12,2) NOT NULL,
    min_amount     DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '使用门槛（商品金额）',
    total_count    INT           NOT NULL DEFAULT 100,
    claimed_count  INT           NOT NULL DEFAULT 0,
    per_user_limit INT           NOT NULL DEFAULT 1,
    start_at       DATETIME      NOT NULL,
    end_at         DATETIME      NOT NULL,
    status         VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/PAUSED/ENDED',
    description    VARCHAR(255)  NULL,
    created_by     BIGINT        NULL,
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_coupon_tpl_status (status, start_at, end_at),
    KEY idx_coupon_tpl_shop (shop_id)
) ENGINE = InnoDB COMMENT = '优惠券模板';

CREATE TABLE IF NOT EXISTS user_coupon (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    coupon_no   VARCHAR(40) NOT NULL,
    template_id BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL,
    shop_id     BIGINT      NULL,
    status      VARCHAR(20) NOT NULL DEFAULT 'UNUSED' COMMENT 'UNUSED/USED/EXPIRED',
    claimed_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    used_at     DATETIME    NULL,
    order_id    BIGINT      NULL,
    order_no    VARCHAR(40) NULL,
    UNIQUE KEY uk_user_coupon_no (coupon_no),
    KEY idx_user_coupon_user (user_id, status),
    KEY idx_user_coupon_tpl (template_id, user_id),
    CONSTRAINT fk_user_coupon_tpl FOREIGN KEY (template_id) REFERENCES coupon_template (id),
    CONSTRAINT fk_user_coupon_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
) ENGINE = InnoDB COMMENT = '用户优惠券';

CREATE TABLE IF NOT EXISTS order_coupon (
    id                BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id          BIGINT        NOT NULL,
    order_no          VARCHAR(40)   NOT NULL,
    user_coupon_id    BIGINT        NOT NULL,
    template_id       BIGINT        NOT NULL,
    coupon_name       VARCHAR(80)   NOT NULL,
    coupon_type       VARCHAR(20)   NOT NULL,
    discount_amount   DECIMAL(12,2) NOT NULL DEFAULT 0,
    allocation_json   TEXT          NULL COMMENT '各店铺分摊金额 JSON',
    status            VARCHAR(20)   NOT NULL DEFAULT 'USED' COMMENT 'USED/RELEASED',
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_order_coupon_order (order_id),
    KEY idx_order_coupon_uc (user_coupon_id)
) ENGINE = InnoDB COMMENT = '订单优惠券使用与分摊记录';

CREATE TABLE IF NOT EXISTS product_review (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id      BIGINT       NOT NULL,
    order_item_id BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    shop_id       BIGINT       NOT NULL,
    spu_id        BIGINT       NOT NULL,
    sku_id        BIGINT       NOT NULL,
    rating        TINYINT      NOT NULL DEFAULT 5,
    content       VARCHAR(1000) NOT NULL DEFAULT '',
    images_json   TEXT         NULL,
    anonymous     TINYINT(1)   NOT NULL DEFAULT 0,
    reply         VARCHAR(1000) NULL,
    replied_at    DATETIME     NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_review_item (order_item_id),
    KEY idx_review_spu (spu_id, created_at),
    KEY idx_review_shop (shop_id, created_at)
) ENGINE = InnoDB COMMENT = '商品评价';

CREATE TABLE IF NOT EXISTS notification (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    type       VARCHAR(30)  NOT NULL DEFAULT 'SYSTEM',
    title      VARCHAR(120) NOT NULL,
    content    VARCHAR(500) NOT NULL DEFAULT '',
    biz_type   VARCHAR(30)  NULL,
    biz_id     BIGINT       NULL,
    read_flag  TINYINT(1)   NOT NULL DEFAULT 0,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_notification_user (user_id, read_flag, id)
) ENGINE = InnoDB COMMENT = '站内通知';

CREATE TABLE IF NOT EXISTS marketing_activity (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title      VARCHAR(100) NOT NULL,
    type       VARCHAR(30)  NOT NULL COMMENT 'FULL_REDUCTION/DISCOUNT/NEW_USER',
    rule_json  TEXT         NULL,
    shop_id    BIGINT       NULL,
    start_at   DATETIME     NOT NULL,
    end_at     DATETIME     NOT NULL,
    status     VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_by BIGINT       NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_activity_status (status, start_at, end_at)
) ENGINE = InnoDB COMMENT = '营销活动';

INSERT IGNORE INTO system_config (config_key, config_value, description) VALUES
    ('home.banners', '[{"title":"新人专享券","subtitle":"领券下单更优惠","link":"/coupons","color":"#ff7a45"},{"title":"品质好店","subtitle":"多店铺一站式购齐","link":"/shops","color":"#4c6ef5"}]', '首页 Banner 卡片（JSON）'),
    ('home.featured_spu_ids', '', '首页精选商品 SPU ID（逗号分隔，空则由系统自动推荐）');

INSERT INTO schema_migration (version, description) VALUES
    ('V7__operation_phase1', '阶段7运营一期：优惠券与分摊/评价/通知/营销活动/首页配置')
ON DUPLICATE KEY UPDATE description = VALUES(description);