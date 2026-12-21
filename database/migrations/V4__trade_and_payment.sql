-- =====================================================================
-- 喵喵购物 V4：阶段 4 交易与支付
-- 收货地址 / 总订单 / 店铺子订单 / 订单明细快照 / 状态日志 / 支付单 / 虚拟卡密发放
-- 幂等：可重复执行
-- =====================================================================

CREATE TABLE IF NOT EXISTS user_address (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT       NOT NULL,
    receiver_name VARCHAR(40)  NOT NULL COMMENT '收货人',
    phone         VARCHAR(20)  NOT NULL COMMENT '手机号',
    province_code VARCHAR(30)  NOT NULL DEFAULT 'OTHER' COMMENT '运费地区编码，如 GUANGDONG',
    province      VARCHAR(40)  NOT NULL COMMENT '省/直辖市',
    city          VARCHAR(40)  NOT NULL COMMENT '市',
    district      VARCHAR(40)  NULL COMMENT '区/县',
    detail        VARCHAR(200) NOT NULL COMMENT '详细地址',
    is_default    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否默认地址',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_addr_user (user_id),
    KEY idx_addr_user_default (user_id, is_default),
    CONSTRAINT fk_addr_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '用户收货地址';

CREATE TABLE IF NOT EXISTS order_main (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_no             VARCHAR(40)   NOT NULL COMMENT '总订单号',
    user_id              BIGINT        NOT NULL COMMENT '买家',
    status               VARCHAR(30)   NOT NULL DEFAULT 'PENDING_PAYMENT'
                         COMMENT 'PENDING_PAYMENT-待支付 PAYMENT_REVIEW-线下转账审核中 PAID-已支付 CANCELLED-已取消',
    goods_amount         DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '商品总额',
    freight_amount       DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '运费总额',
    payable_amount       DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '应付总额',
    paid_amount          DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '实付金额',
    payment_method       VARCHAR(30)   NULL COMMENT 'MOCK-模拟支付 OFFLINE_TRANSFER-线下转账',
    receiver_name        VARCHAR(40)   NOT NULL COMMENT '收货人快照',
    receiver_phone       VARCHAR(20)   NOT NULL COMMENT '手机号快照',
    receiver_province_code VARCHAR(30) NOT NULL DEFAULT 'OTHER' COMMENT '地区编码快照',
    receiver_region      VARCHAR(100)  NOT NULL COMMENT '省市区快照',
    receiver_address     VARCHAR(260)  NOT NULL COMMENT '详细地址快照',
    buyer_remark         VARCHAR(255)  NULL COMMENT '买家留言',
    pay_timeout_at       DATETIME      NULL COMMENT '支付截止时间',
    paid_at              DATETIME      NULL,
    cancelled_at         DATETIME      NULL,
    cancel_reason        VARCHAR(255)  NULL,
    created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_order_no (order_no),
    KEY idx_order_user (user_id, created_at),
    KEY idx_order_status_timeout (status, pay_timeout_at),
    CONSTRAINT fk_order_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
) ENGINE = InnoDB COMMENT = '总订单（按买家一次结算生成）';

CREATE TABLE IF NOT EXISTS order_sub (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id             BIGINT        NOT NULL,
    order_no             VARCHAR(40)   NOT NULL,
    sub_order_no         VARCHAR(48)   NOT NULL COMMENT '店铺子订单号',
    shop_id              BIGINT        NOT NULL,
    shop_name            VARCHAR(100)  NOT NULL COMMENT '店铺名称快照',
    user_id              BIGINT        NOT NULL,
    status               VARCHAR(30)   NOT NULL DEFAULT 'PENDING_PAYMENT',
    goods_amount         DECIMAL(12,2) NOT NULL DEFAULT 0,
    freight_amount       DECIMAL(12,2) NOT NULL DEFAULT 0,
    payable_amount       DECIMAL(12,2) NOT NULL DEFAULT 0,
    receiver_name        VARCHAR(40)   NOT NULL,
    receiver_phone       VARCHAR(20)   NOT NULL,
    receiver_region      VARCHAR(100)  NOT NULL,
    receiver_address     VARCHAR(260)  NOT NULL,
    buyer_remark         VARCHAR(255)  NULL,
    created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_sub_order_no (sub_order_no),
    KEY idx_sub_order (order_id),
    KEY idx_sub_shop (shop_id, status),
    KEY idx_sub_user (user_id),
    CONSTRAINT fk_sub_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_sub_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '店铺子订单（按店铺拆分）';

CREATE TABLE IF NOT EXISTS order_item (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id             BIGINT        NOT NULL,
    sub_order_id         BIGINT        NOT NULL,
    shop_id              BIGINT        NOT NULL,
    spu_id               BIGINT        NOT NULL,
    sku_id               BIGINT        NOT NULL,
    spu_name             VARCHAR(150)  NOT NULL COMMENT '商品名称快照',
    sku_code             VARCHAR(64)   NOT NULL COMMENT 'SKU 编码快照',
    spec_json            VARCHAR(500)  NULL COMMENT '规格快照',
    image_url            VARCHAR(500)  NULL COMMENT '图片快照',
    product_type         VARCHAR(20)   NOT NULL DEFAULT 'PHYSICAL' COMMENT 'PHYSICAL / VIRTUAL',
    virtual_delivery_type VARCHAR(20)  NOT NULL DEFAULT 'NONE',
    unit_price           DECIMAL(12,2) NOT NULL COMMENT '下单单价快照',
    quantity             INT           NOT NULL,
    total_amount         DECIMAL(12,2) NOT NULL COMMENT '小计快照',
    created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_item_order (order_id),
    KEY idx_item_sub (sub_order_id),
    KEY idx_item_sku (sku_id),
    CONSTRAINT fk_item_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_item_sub FOREIGN KEY (sub_order_id) REFERENCES order_sub (id)
) ENGINE = InnoDB COMMENT = '订单明细（商品/价格快照）';

CREATE TABLE IF NOT EXISTS order_status_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id      BIGINT       NOT NULL,
    sub_order_id  BIGINT       NULL,
    from_status   VARCHAR(30)  NULL,
    to_status     VARCHAR(30)  NOT NULL,
    operator_type VARCHAR(20)  NOT NULL DEFAULT 'SYSTEM' COMMENT 'BUYER/MERCHANT/PLATFORM/SYSTEM',
    operator_id   BIGINT       NULL,
    remark        VARCHAR(255) NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_oslog_order (order_id, id),
    CONSTRAINT fk_oslog_order FOREIGN KEY (order_id) REFERENCES order_main (id)
) ENGINE = InnoDB COMMENT = '订单状态变更日志';

CREATE TABLE IF NOT EXISTS payment_record (
    id             BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    payment_no     VARCHAR(48)   NOT NULL COMMENT '支付单号',
    order_id       BIGINT        NOT NULL,
    order_no       VARCHAR(40)   NOT NULL,
    user_id        BIGINT        NOT NULL,
    method         VARCHAR(30)   NOT NULL COMMENT 'MOCK-模拟支付 OFFLINE_TRANSFER-线下转账',
    amount         DECIMAL(12,2) NOT NULL,
    status         VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/FAILED/CANCELLED',
    channel_txn_no VARCHAR(100)  NULL COMMENT '支付流水/转账单号',
    payer_name     VARCHAR(60)   NULL COMMENT '线下转账付款人',
    remark         VARCHAR(255)  NULL,
    paid_at        DATETIME      NULL,
    reviewed_by    BIGINT        NULL,
    reviewed_at    DATETIME      NULL,
    review_remark  VARCHAR(255)  NULL,
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_payment_no (payment_no),
    KEY idx_pay_order (order_id),
    KEY idx_pay_method_status (method, status, created_at),
    CONSTRAINT fk_pay_order FOREIGN KEY (order_id) REFERENCES order_main (id)
) ENGINE = InnoDB COMMENT = '支付记录（模拟支付 / 线下转账审核）';

CREATE TABLE IF NOT EXISTS order_card (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id      BIGINT       NOT NULL,
    sub_order_id  BIGINT       NOT NULL,
    order_item_id BIGINT       NOT NULL,
    sku_id        BIGINT       NOT NULL,
    card_key_id   BIGINT       NOT NULL COMMENT 'card_key.id',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_order_card_key (card_key_id),
    KEY idx_ocard_item (order_item_id),
    KEY idx_ocard_order (order_id),
    CONSTRAINT fk_ocard_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_ocard_card FOREIGN KEY (card_key_id) REFERENCES card_key (id)
) ENGINE = InnoDB COMMENT = '订单卡密发放记录（支付成功后分配）';

-- 线下转账收款信息（平台后台可改 / 系统配置管理）
INSERT IGNORE INTO system_config (config_key, config_value, description) VALUES
    ('payment.offline_account_name', '喵喵购物（平台对公）', '线下转账收款户名'),
    ('payment.offline_bank_name', '中国工商银行 示例支行', '线下转账收款银行'),
    ('payment.offline_account_no', '6222 0000 0000 0000 000', '线下转账收款账号'),
    ('payment.offline_tip', '请使用本人账户转账，并在转账备注中填写订单号；平台财务核实到账后自动更新订单状态。', '线下转账提示');

-- 首页公告同步为已支持下单支付（仅当仍是阶段 3 的旧文案时更新，避免覆盖自定义公告）
UPDATE system_config
SET config_value = '欢迎来到喵喵购物！多店铺统一结算、模拟支付与线下转账已上线，买好物就来喵喵购物～'
WHERE config_key = 'home.notice'
  AND config_value LIKE '%阶段 4 开放%';

INSERT INTO schema_migration (version, description) VALUES
    ('V4__trade_and_payment', '阶段4 交易与支付：地址/订单/快照/预占/模拟支付/线下转账')
ON DUPLICATE KEY UPDATE description = VALUES(description);