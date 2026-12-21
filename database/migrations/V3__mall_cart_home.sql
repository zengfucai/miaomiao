-- =====================================================================
-- 喵喵购物 V3：阶段 3 商城前台（购物车 + 首页配置）
-- 幂等：可重复执行
-- =====================================================================

CREATE TABLE IF NOT EXISTS cart_item (
    id         BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT      NOT NULL,
    shop_id    BIGINT      NOT NULL,
    spu_id     BIGINT      NOT NULL,
    sku_id     BIGINT      NOT NULL,
    quantity   INT         NOT NULL DEFAULT 1,
    checked    TINYINT(1)  NOT NULL DEFAULT 1 COMMENT '是否勾选参与结算',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_cart_user_sku (user_id, sku_id),
    KEY idx_cart_user (user_id),
    KEY idx_cart_shop (shop_id),
    CONSTRAINT fk_cart_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_cart_spu FOREIGN KEY (spu_id) REFERENCES product_spu (id),
    CONSTRAINT fk_cart_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id)
) ENGINE = InnoDB COMMENT = '购物车（按用户 + SKU 唯一，按店铺分组展示）';

-- 首页与搜索配置（幂等）
INSERT IGNORE INTO system_config (config_key, config_value, description) VALUES
    ('home.banner_title', '好物与好店，都在喵喵购物', '首页 Banner 主标题'),
    ('home.banner_subtitle', '平台自营 + 第三方商家 · 实体商品与虚拟卡密一站式购齐', '首页 Banner 副标题'),
    ('home.notice', '欢迎来到喵喵购物！商城前台已上线，下单与支付将在阶段 4 开放，可先加购物车体验。', '首页公告'),
    ('search.hot_keywords', '会员,零食,手机,电脑配件,男装,女装,日用百货', '搜索热门关键词（逗号分隔）');

INSERT INTO schema_migration (version, description) VALUES
    ('V3__mall_cart_home', '阶段3 商城前台：购物车 + 首页配置')
ON DUPLICATE KEY UPDATE description = VALUES(description);