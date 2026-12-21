-- =====================================================================
-- 喵喵购物 V8：阶段 7 二期（WebSocket 实时聊天消息）
-- =====================================================================

CREATE TABLE IF NOT EXISTS chat_message (
    id          BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sender_id   BIGINT        NOT NULL,
    receiver_id BIGINT        NOT NULL,
    shop_id     BIGINT        NULL COMMENT '咨询店铺（可选）',
    content     VARCHAR(1000) NOT NULL,
    msg_type    VARCHAR(20)   NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/IMAGE/ORDER',
    read_flag   TINYINT(1)    NOT NULL DEFAULT 0,
    read_at     DATETIME      NULL,
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_chat_sender_receiver (sender_id, receiver_id, id),
    KEY idx_chat_receiver (receiver_id, read_flag),
    KEY idx_chat_shop (shop_id)
) ENGINE = InnoDB COMMENT = '站内聊天消息';

-- 订单子单记录优惠券分摊抵扣，供结算与对账口径扣减（商家承担优惠）
-- 幂等：旧库可能已存在该列，重复执行迁移时跳过
SET @mm_db := DATABASE();
SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'order_sub' AND COLUMN_NAME = 'coupon_amount') = 0,
    'ALTER TABLE order_sub ADD COLUMN coupon_amount DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT ''优惠券分摊抵扣金额'' AFTER refunded_amount',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;

INSERT INTO schema_migration (version, description) VALUES
    ('V8__chat_websocket', '阶段7二期：WebSocket 实时聊天消息表')
ON DUPLICATE KEY UPDATE description = VALUES(description);