-- V13: 验收数据一致性修复（可重复执行）
-- 1) 名称含“包邮”的运费模板必须是真包邮，清掉历史首件/续件费用
UPDATE freight_rule r
JOIN freight_template t ON t.id = r.template_id
SET r.first_price = 0.00,
    r.additional_price = 0.00,
    r.free_enabled = 1
WHERE t.name LIKE '%包邮%';

UPDATE freight_template
SET free_enabled = 1,
    free_amount = NULL
WHERE name LIKE '%包邮%';

-- 2) 商品“已售”按真实支付订单数量回算，店铺已售=在售商品已售之和，避免两处数字打架
UPDATE product_spu p
SET p.sales_count = COALESCE((
    SELECT SUM(oi.quantity)
    FROM order_item oi
    JOIN order_main o ON o.id = oi.order_id
    WHERE oi.spu_id = p.id
      AND o.paid_at IS NOT NULL
      AND o.status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
), 0);

-- 3) 测试商品隔离：测试命名商品强制下架，避免出现在首页/热搜
UPDATE product_spu
SET status = 'OFF_SALE'
WHERE (name LIKE '%测试%' OR name LIKE '%test%' OR name LIKE '%冒烟%')
  AND status <> 'OFF_SALE';
