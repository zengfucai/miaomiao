-- =====================================================================
-- 喵喵购物 V6：阶段 6 财务
-- 佣金规则与快照 / 商家账户 / 结算单 / 提现 / 资金流水 / 对账
-- 幂等：可重复执行
-- =====================================================================

CREATE TABLE IF NOT EXISTS commission_rule (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(100) NOT NULL COMMENT '规则名称',
    scope_type  VARCHAR(20)  NOT NULL DEFAULT 'GLOBAL' COMMENT 'GLOBAL-全平台 CATEGORY-按类目 SHOP-按店铺',
    scope_id    BIGINT       NULL COMMENT '类目ID或店铺ID（GLOBAL 为空）',
    rate        DECIMAL(7,4) NOT NULL DEFAULT 0.0500 COMMENT '佣金比例（0.0500 = 5%）',
    priority    INT          NOT NULL DEFAULT 0 COMMENT '优先级，越大越优先',
    enabled     TINYINT(1)   NOT NULL DEFAULT 1,
    remark      VARCHAR(255) NULL,
    created_by  BIGINT       NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_rule_scope (scope_type, scope_id, enabled),
    KEY idx_rule_enabled (enabled, priority)
) ENGINE = InnoDB COMMENT = '平台佣金规则';

CREATE TABLE IF NOT EXISTS order_commission (
    id                          BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id                    BIGINT        NOT NULL,
    sub_order_id                BIGINT        NOT NULL,
    shop_id                     BIGINT        NOT NULL,
    order_item_id               BIGINT        NOT NULL,
    spu_id                      BIGINT        NOT NULL,
    category_id                 BIGINT        NULL,
    rule_id                     BIGINT        NULL,
    rule_name                   VARCHAR(100)  NULL COMMENT '规则名称快照',
    rate                        DECIMAL(7,4)  NOT NULL DEFAULT 0 COMMENT '佣金比例快照',
    base_amount                 DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '计佣基数（商品小计）',
    commission_amount           DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '原始佣金',
    refunded_base_amount        DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '已退款基数',
    refunded_commission_amount  DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '已退还佣金',
    status                      VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待结算 SETTLED-已结算 WAIVED-已冲销',
    created_at                  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_comm_item (order_item_id),
    KEY idx_comm_order (order_id),
    KEY idx_comm_sub (sub_order_id),
    KEY idx_comm_shop (shop_id, status, created_at),
    CONSTRAINT fk_comm_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_comm_item FOREIGN KEY (order_item_id) REFERENCES order_item (id),
    CONSTRAINT fk_comm_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '订单佣金快照（按订单明细）';

CREATE TABLE IF NOT EXISTS merchant_account (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    shop_id              BIGINT        NOT NULL,
    shop_name            VARCHAR(100)  NOT NULL DEFAULT '',
    available_balance    DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '可用余额',
    frozen_balance       DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '提现冻结金额',
    total_income         DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '累计结算收入',
    total_withdrawn      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '累计已提现',
    created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_account_shop (shop_id),
    CONSTRAINT fk_account_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '店铺资金账户';

CREATE TABLE IF NOT EXISTS merchant_settlement (
    id                BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_no     VARCHAR(48)   NOT NULL,
    order_id          BIGINT        NOT NULL,
    order_no          VARCHAR(40)   NOT NULL,
    sub_order_id      BIGINT        NOT NULL,
    sub_order_no      VARCHAR(48)   NOT NULL,
    shop_id           BIGINT        NOT NULL,
    shop_name         VARCHAR(100)  NOT NULL DEFAULT '',
    goods_amount      DECIMAL(12,2) NOT NULL DEFAULT 0,
    freight_amount    DECIMAL(12,2) NOT NULL DEFAULT 0,
    refunded_amount   DECIMAL(12,2) NOT NULL DEFAULT 0,
    commission_amount DECIMAL(12,2) NOT NULL DEFAULT 0,
    settle_amount     DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '商家应结金额 = 货款-退款+运费-净佣金',
    status            VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待结算 SETTLED-已结算 CANCELLED-已取消',
    settled_at        DATETIME      NULL,
    settled_by        BIGINT        NULL,
    remark            VARCHAR(255)  NULL,
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_settlement_no (settlement_no),
    UNIQUE KEY uk_settlement_sub (sub_order_id),
    KEY idx_settlement_shop (shop_id, status, created_at),
    KEY idx_settlement_order (order_id),
    CONSTRAINT fk_settlement_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_settlement_sub FOREIGN KEY (sub_order_id) REFERENCES order_sub (id),
    CONSTRAINT fk_settlement_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '商家结算单（按店铺子订单）';

CREATE TABLE IF NOT EXISTS withdrawal_request (
    id             BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    withdrawal_no  VARCHAR(48)   NOT NULL,
    shop_id        BIGINT        NOT NULL,
    shop_name      VARCHAR(100)  NOT NULL DEFAULT '',
    amount         DECIMAL(12,2) NOT NULL,
    account_name   VARCHAR(60)   NOT NULL COMMENT '收款户名',
    bank_name      VARCHAR(100)  NOT NULL COMMENT '开户行',
    account_no     VARCHAR(60)   NOT NULL COMMENT '收款账号',
    status         VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待审核 PAID-已打款 REJECTED-已驳回',
    reject_reason  VARCHAR(255)  NULL,
    applied_by     BIGINT        NULL,
    reviewed_by    BIGINT        NULL,
    reviewed_at    DATETIME      NULL,
    remark         VARCHAR(255)  NULL,
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_withdrawal_no (withdrawal_no),
    KEY idx_withdrawal_shop (shop_id, status, created_at),
    KEY idx_withdrawal_status (status, created_at),
    CONSTRAINT fk_withdrawal_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '商家提现申请';

CREATE TABLE IF NOT EXISTS fund_ledger (
    id                BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    ledger_no         VARCHAR(48)   NOT NULL,
    shop_id           BIGINT        NOT NULL,
    type              VARCHAR(30)   NOT NULL COMMENT 'SETTLEMENT_INCOME/REFUND_ADJUSTMENT/WITHDRAW_FREEZE/WITHDRAW_PAID/WITHDRAW_REJECT',
    amount            DECIMAL(12,2) NOT NULL DEFAULT 0,
    available_change  DECIMAL(12,2) NOT NULL DEFAULT 0,
    frozen_change     DECIMAL(12,2) NOT NULL DEFAULT 0,
    available_after   DECIMAL(14,2) NOT NULL DEFAULT 0,
    frozen_after      DECIMAL(14,2) NOT NULL DEFAULT 0,
    biz_type          VARCHAR(30)   NULL,
    biz_id            BIGINT        NULL,
    biz_no            VARCHAR(60)   NULL,
    operator_type     VARCHAR(20)   NOT NULL DEFAULT 'SYSTEM',
    operator_id       BIGINT        NULL,
    remark            VARCHAR(255)  NULL,
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ledger_no (ledger_no),
    KEY idx_ledger_shop (shop_id, created_at),
    KEY idx_ledger_type (type, created_at)
) ENGINE = InnoDB COMMENT = '商家资金流水';

CREATE TABLE IF NOT EXISTS finance_reconciliation (
    id                         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recon_no                   VARCHAR(48)   NOT NULL,
    period_start               DATE          NOT NULL,
    period_end                 DATE          NOT NULL,
    paid_amount                DECIMAL(14,2) NOT NULL DEFAULT 0,
    refunded_amount            DECIMAL(14,2) NOT NULL DEFAULT 0,
    net_collected              DECIMAL(14,2) NOT NULL DEFAULT 0,
    commission_amount          DECIMAL(14,2) NOT NULL DEFAULT 0,
    settlement_total           DECIMAL(14,2) NOT NULL DEFAULT 0,
    unsettled_amount           DECIMAL(14,2) NOT NULL DEFAULT 0,
    settled_amount             DECIMAL(14,2) NOT NULL DEFAULT 0,
    pending_settlement_amount  DECIMAL(14,2) NOT NULL DEFAULT 0,
    withdrawal_amount          DECIMAL(14,2) NOT NULL DEFAULT 0,
    check_diff                 DECIMAL(14,2) NOT NULL DEFAULT 0,
    status                     VARCHAR(20)   NOT NULL DEFAULT 'BALANCED' COMMENT 'BALANCED-账平 DIFF-存在差异',
    detail_json                MEDIUMTEXT    NULL,
    created_by                 BIGINT        NULL,
    created_at                 DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_recon_no (recon_no),
    KEY idx_recon_period (period_start, period_end),
    CONSTRAINT fk_recon_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
) ENGINE = InnoDB COMMENT = '平台财务对账记录';

-- 默认全平台佣金规则（5%），仅当不存在任何全平台规则时插入
INSERT INTO commission_rule (name, scope_type, scope_id, rate, priority, enabled, remark)
SELECT '默认平台技术服务费', 'GLOBAL', NULL, 0.0500, 0, 1, '系统初始化默认佣金比例 5%'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM commission_rule WHERE scope_type = 'GLOBAL');

-- 首页公告与阶段说明（仅更新旧文案）
UPDATE system_config
SET config_value = '欢迎来到喵喵购物！交易、履约售后与商家结算提现已上线，多店铺购物更安心～'
WHERE config_key = 'home.notice'
  AND config_value LIKE '%售后保障已上线%';

INSERT INTO schema_migration (version, description) VALUES
    ('V6__finance_settlement', '阶段6 财务：佣金规则与快照/商家账户/结算/提现/资金流水/对账')
ON DUPLICATE KEY UPDATE description = VALUES(description);