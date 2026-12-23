-- 2026-12-25: 旧的“新商家前 3 件商品人工审核”规则会阻断销售，
-- 与当前“前 3 件自动上架、同步抽检”的规则和商家端文案不一致。
-- 仅释放历史上明确因该旧规则进入 PENDING_REVIEW、且基础机器审核条件仍满足的实体商品。
-- 敏感词、主图缺失、价格异常、运费模板缺失等商品不会命中本迁移。

UPDATE product_spu p
JOIN product_review_record r
  ON r.spu_id = p.id
 AND r.id = (SELECT MAX(x.id) FROM product_review_record x WHERE x.spu_id = p.id)
SET p.status = 'ON_SALE',
    p.approved = 1,
    p.reject_reason = NULL,
    p.published_at = COALESCE(p.published_at, NOW())
WHERE p.status = 'PENDING_REVIEW'
  AND p.product_type = 'PHYSICAL'
  AND r.action = 'SUBMIT'
  AND r.reason LIKE '%新商家前 3 件商品人工审核%'
  AND p.main_image IS NOT NULL
  AND p.main_image <> ''
  AND p.category_id IS NOT NULL
  AND p.freight_template_id IS NOT NULL
  AND EXISTS (
      SELECT 1 FROM product_sku s
      WHERE s.spu_id = p.id AND s.status = 'ACTIVE' AND s.price > 0.01
  )
  AND NOT EXISTS (
      SELECT 1 FROM product_sku s
      WHERE s.spu_id = p.id AND s.status = 'ACTIVE' AND s.price <= 0.01
  );

INSERT INTO product_review_record(spu_id, action, operator_id, operator_name, reason, created_at)
SELECT p.id, 'AUTO_APPROVE', NULL, '系统自动审核',
       '规则升级：新商家前 3 件改为自动上架并同步抽检，历史待复核商品自动释放',
       NOW()
FROM product_spu p
WHERE p.status = 'ON_SALE'
  AND p.product_type = 'PHYSICAL'
  AND p.approved = 1
  AND NOT EXISTS (
      SELECT 1 FROM product_review_record r
      WHERE r.spu_id = p.id
        AND r.action = 'AUTO_APPROVE'
        AND r.reason LIKE '规则升级：新商家前 3 件%'
  )
  AND EXISTS (
      SELECT 1 FROM product_review_record r
      WHERE r.spu_id = p.id
        AND r.action = 'SUBMIT'
        AND r.reason LIKE '%新商家前 3 件商品人工审核%'
  );
