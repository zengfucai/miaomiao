-- V14: 清理仍出现在首页/店铺列表的明显测试数据（可重复执行）
-- 只处理明确的占位命名，不触碰正常商品与店铺

-- 1) hhhh 这类重复字符占位商品强制下架
UPDATE product_spu
SET status = 'OFF_SALE',
    updated_at = NOW()
WHERE status = 'ON_SALE'
  AND (LOWER(name) = 'hhhh' OR (CHAR_LENGTH(name) >= 4 AND name = REPEAT(LEFT(name, 1), CHAR_LENGTH(name))));

-- 2) 仅剩测试商品、且店名为明显测试占位的店铺，转为关闭
UPDATE shop s
SET s.status = 'CLOSED',
    s.updated_at = NOW()
WHERE s.status = 'OPEN'
  AND s.shop_name IN ('HUAWEI', 'TEST', 'test')
  AND NOT EXISTS (
      SELECT 1 FROM product_spu p
      WHERE p.shop_id = s.id AND p.status = 'ON_SALE'
  );

-- 3) 清掉对应测试搜索词，避免继续进入热搜
DELETE FROM search_keyword_log
WHERE LOWER(keyword) IN ('hhhh', 'huawei');
