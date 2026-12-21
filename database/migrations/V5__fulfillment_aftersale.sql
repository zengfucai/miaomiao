-- =====================================================================
-- 喵喵购物 V5：阶段 5 履约与售后
-- 多包裹发货 / 物流轨迹 / 虚拟商品交付 / 自动确认收货 / 退款退货换货 / 平台介入
-- 幂等：可重复执行
-- =====================================================================

DROP PROCEDURE IF EXISTS mm_v5_add_col;
DELIMITER $$
CREATE PROCEDURE mm_v5_add_col(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_def VARCHAR(500))
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_col) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_col, '` ', p_def);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

CALL mm_v5_add_col('order_main', 'refunded_amount', 'DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT ''已退款金额''');
CALL mm_v5_add_col('order_sub', 'refunded_amount', 'DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT ''已退款金额''');
CALL mm_v5_add_col('order_sub', 'shipped_at', 'DATETIME NULL COMMENT ''首次发货时间''');
CALL mm_v5_add_col('order_sub', 'completed_at', 'DATETIME NULL COMMENT ''确认收货/完成时间''');
CALL mm_v5_add_col('order_item', 'shipped_quantity', 'INT NOT NULL DEFAULT 0 COMMENT ''已发货数量''');
CALL mm_v5_add_col('order_item', 'refunded_quantity', 'INT NOT NULL DEFAULT 0 COMMENT ''已退款数量''');
CALL mm_v5_add_col('order_item', 'refunded_amount', 'DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT ''已退款金额''');
DROP PROCEDURE IF EXISTS mm_v5_add_col;

CREATE TABLE IF NOT EXISTS order_delivery (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    delivery_no   VARCHAR(48)  NOT NULL COMMENT '包裹/发货单号',
    order_id      BIGINT       NOT NULL,
    sub_order_id  BIGINT       NOT NULL,
    shop_id       BIGINT       NOT NULL,
    carrier       VARCHAR(60)  NOT NULL COMMENT '物流公司',
    tracking_no   VARCHAR(80)  NOT NULL COMMENT '物流单号',
    status        VARCHAR(20)  NOT NULL DEFAULT 'SHIPPED' COMMENT 'SHIPPED-运输中 DELIVERED-已签收',
    remark        VARCHAR(255) NULL,
    shipped_by    BIGINT       NULL,
    shipped_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    delivered_at  DATETIME     NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_delivery_no (delivery_no),
    KEY idx_delivery_sub (sub_order_id),
    KEY idx_delivery_order (order_id),
    KEY idx_delivery_shop (shop_id, created_at),
    CONSTRAINT fk_delivery_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_delivery_sub FOREIGN KEY (sub_order_id) REFERENCES order_sub (id)
) ENGINE = InnoDB COMMENT = '订单发货包裹（同一子订单可拆多个包裹）';

CREATE TABLE IF NOT EXISTS order_delivery_item (
    id             BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    delivery_id    BIGINT NOT NULL,
    order_item_id  BIGINT NOT NULL,
    quantity       INT    NOT NULL,
    KEY idx_ditem_delivery (delivery_id),
    KEY idx_ditem_item (order_item_id),
    CONSTRAINT fk_ditem_delivery FOREIGN KEY (delivery_id) REFERENCES order_delivery (id) ON DELETE CASCADE,
    CONSTRAINT fk_ditem_item FOREIGN KEY (order_item_id) REFERENCES order_item (id)
) ENGINE = InnoDB COMMENT = '包裹内商品明细';

CREATE TABLE IF NOT EXISTS order_logistics_trace (
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    delivery_id  BIGINT       NOT NULL,
    trace_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    description  VARCHAR(255) NOT NULL,
    location     VARCHAR(100) NULL,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_trace_delivery (delivery_id, trace_time),
    CONSTRAINT fk_trace_delivery FOREIGN KEY (delivery_id) REFERENCES order_delivery (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '物流轨迹（节点）';

CREATE TABLE IF NOT EXISTS order_virtual_delivery (
    id              BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id        BIGINT        NOT NULL,
    sub_order_id    BIGINT        NOT NULL,
    order_item_id   BIGINT        NOT NULL,
    shop_id         BIGINT        NOT NULL,
    delivery_type   VARCHAR(30)   NOT NULL COMMENT 'CARD_KEY/REDEEM_CODE/DIGITAL_FILE/MEMBERSHIP/CUSTOM',
    delivery_content VARCHAR(1000) NULL COMMENT '交付内容（卡密在订单详情展示、数字文件为下载地址等）',
    status          VARCHAR(20)   NOT NULL DEFAULT 'DELIVERED' COMMENT 'DELIVERED-已交付',
    delivered_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_vdelivery_item (order_item_id),
    KEY idx_vdelivery_order (order_id),
    CONSTRAINT fk_vdelivery_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_vdelivery_item FOREIGN KEY (order_item_id) REFERENCES order_item (id)
) ENGINE = InnoDB COMMENT = '虚拟商品交付记录';

CREATE TABLE IF NOT EXISTS aftersale (
    id                   BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    after_sale_no        VARCHAR(48)   NOT NULL COMMENT '售后单号',
    order_id             BIGINT        NOT NULL,
    sub_order_id         BIGINT        NOT NULL,
    shop_id              BIGINT        NOT NULL,
    order_item_id        BIGINT        NOT NULL,
    user_id              BIGINT        NOT NULL,
    type                 VARCHAR(30)   NOT NULL COMMENT 'REFUND_ONLY-仅退款 RETURN_REFUND-退货退款 EXCHANGE-换货',
    quantity             INT           NOT NULL COMMENT '申请数量',
    refund_amount        DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT '退款金额（换货为 0）',
    reason               VARCHAR(100)  NOT NULL COMMENT '申请原因',
    description          VARCHAR(500)  NULL,
    evidence             VARCHAR(500)  NULL COMMENT '凭证说明/图片 URL',
    status               VARCHAR(30)   NOT NULL DEFAULT 'PENDING'
                         COMMENT 'PENDING-待商家处理 WAIT_RETURN-待买家退货 RETURNED-待商家收货 REFUNDED-已退款 EXCHANGED-换货已寄出 REJECTED-商家已驳回 PLATFORM-平台介入中 CLOSED-已关闭 CANCELLED-买家已撤销',
    merchant_remark      VARCHAR(255)  NULL,
    reject_reason        VARCHAR(255)  NULL,
    return_carrier       VARCHAR(60)   NULL,
    return_tracking_no   VARCHAR(80)   NULL,
    return_shipped_at    DATETIME      NULL,
    exchange_carrier     VARCHAR(60)   NULL,
    exchange_tracking_no VARCHAR(80)   NULL,
    exchange_shipped_at  DATETIME      NULL,
    platform_operator_id BIGINT        NULL,
    platform_result      VARCHAR(30)   NULL COMMENT 'APPROVE / REJECT',
    platform_remark      VARCHAR(255)  NULL,
    platform_time        DATETIME      NULL,
    completed_at         DATETIME      NULL,
    created_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_aftersale_no (after_sale_no),
    KEY idx_as_order (order_id),
    KEY idx_as_sub (sub_order_id),
    KEY idx_as_shop_status (shop_id, status, created_at),
    KEY idx_as_user (user_id, created_at),
    KEY idx_as_item (order_item_id),
    CONSTRAINT fk_as_order FOREIGN KEY (order_id) REFERENCES order_main (id),
    CONSTRAINT fk_as_item FOREIGN KEY (order_item_id) REFERENCES order_item (id)
) ENGINE = InnoDB COMMENT = '售后申请单（仅退款/退货退款/换货）';

CREATE TABLE IF NOT EXISTS aftersale_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    after_sale_id  BIGINT       NOT NULL,
    from_status    VARCHAR(30)  NULL,
    to_status      VARCHAR(30)  NOT NULL,
    operator_type  VARCHAR(20)  NOT NULL COMMENT 'BUYER/MERCHANT/PLATFORM/SYSTEM',
    operator_id    BIGINT       NULL,
    remark         VARCHAR(255) NULL,
    created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_aslog (after_sale_id, id),
    CONSTRAINT fk_aslog_as FOREIGN KEY (after_sale_id) REFERENCES aftersale (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '售后状态流转日志';

CREATE TABLE IF NOT EXISTS refund_record (
    id            BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    refund_no     VARCHAR(48)   NOT NULL COMMENT '退款单号',
    after_sale_id BIGINT        NOT NULL,
    order_id      BIGINT        NOT NULL,
    sub_order_id  BIGINT        NOT NULL,
    user_id       BIGINT        NOT NULL,
    amount        DECIMAL(12,2) NOT NULL,
    type          VARCHAR(30)   NOT NULL COMMENT 'REFUND_ONLY/RETURN_REFUND/PLATFORM',
    channel       VARCHAR(20)   NOT NULL DEFAULT 'MOCK' COMMENT 'MOCK-模拟原路退回',
    status        VARCHAR(20)   NOT NULL DEFAULT 'SUCCESS',
    operator_type VARCHAR(20)   NOT NULL,
    operator_id   BIGINT        NULL,
    remark        VARCHAR(255)  NULL,
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refund_as (after_sale_id),
    KEY idx_refund_order (order_id),
    CONSTRAINT fk_refund_as FOREIGN KEY (after_sale_id) REFERENCES aftersale (id)
) ENGINE = InnoDB COMMENT = '退款记录（演示环境模拟原路退回）';

-- 平台售后介入权限
INSERT INTO sys_permission (code, name, module, scope) VALUES
    ('admin:aftersale:manage', '售后介入处理', 'admin', 'PLATFORM')
ON DUPLICATE KEY UPDATE name = VALUES(name), module = VALUES(module), scope = VALUES(scope);

INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code = 'admin:aftersale:manage'
WHERE r.code IN ('SUPER_ADMIN', 'PLATFORM_FINANCE');

-- 首页公告（仅更新旧文案）
UPDATE system_config
SET config_value = '欢迎来到喵喵购物！多店铺统一结算、模拟支付、线下转账、多包裹发货与售后保障已上线～'
WHERE config_key = 'home.notice'
  AND config_value LIKE '%模拟支付与线下转账已上线%';

INSERT INTO schema_migration (version, description) VALUES
    ('V5__fulfillment_aftersale', '阶段5 履约与售后：多包裹发货/物流/虚拟交付/自动确认/售后与平台介入')
ON DUPLICATE KEY UPDATE description = VALUES(description);