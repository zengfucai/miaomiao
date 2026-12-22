-- V12 全面验收修复：充值凭证/双人复核、配送方式、测试数据清理、店铺名唯一（可重复执行，字段由后端启动幂等补齐）

ALTER TABLE recharge_order ADD COLUMN proof_image_url VARCHAR(500) NULL COMMENT '转账凭证图片地址';
ALTER TABLE recharge_order ADD COLUMN transfer_account VARCHAR(120) NULL COMMENT '付款账户/尾号';
ALTER TABLE recharge_order ADD COLUMN first_reviewer BIGINT NULL COMMENT '大额充值首审管理员';
ALTER TABLE recharge_order ADD COLUMN first_reviewed_at DATETIME NULL COMMENT '大额充值首审时间';
ALTER TABLE order_main ADD COLUMN delivery_method VARCHAR(30) NULL DEFAULT 'EXPRESS' COMMENT '配送方式：EXPRESS/EXPRESS_FAST/PICKUP';

-- 清理明显测试店铺/商品与热搜测试词（仅处理测试命名数据，不影响真实业务数据）
UPDATE shop SET status = 'CLOSED', updated_at = NOW()
WHERE shop_name REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test' AND status <> 'CLOSED';
UPDATE product_spu p JOIN shop s ON s.id = p.shop_id
SET p.status = 'OFF_SALE', p.updated_at = NOW()
WHERE (p.spu_name REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test' OR s.status = 'CLOSED')
  AND p.status NOT IN ('OFF_SALE');
DELETE FROM search_keyword_log WHERE keyword REGEXP '测试|阶段[0-9]|冒烟|E2E|smoke|test';

-- 同名店铺保留最早一家，其余加后缀，再建立全局唯一索引
UPDATE shop s
JOIN (SELECT shop_name, MIN(id) AS keep_id FROM shop GROUP BY shop_name HAVING COUNT(*) > 1) d
  ON s.shop_name = d.shop_name AND s.id <> d.keep_id
SET s.shop_name = CONCAT(s.shop_name, '（', s.id, '）');
ALTER TABLE shop ADD UNIQUE KEY uk_shop_name (shop_name);