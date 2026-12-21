-- 订单明细级优惠券分摊金额：用于售后退款按商品实付比例计算退款金额
SET @mm_db := DATABASE();
SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'order_item' AND COLUMN_NAME = 'coupon_amount') = 0,
    'ALTER TABLE order_item ADD COLUMN coupon_amount DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT ''优惠券在订单明细上的分摊抵扣金额'' AFTER total_amount',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;