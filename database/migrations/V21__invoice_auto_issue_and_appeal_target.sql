-- 1225 复测：电子发票支付后自动开具；历史已支付待开票订单补齐发票号
UPDATE order_invoice i
JOIN order_main o ON o.id = i.order_id
SET i.status = 'ISSUED',
    i.invoice_no = CONCAT('FP', DATE_FORMAT(NOW(), '%Y%m%d'), LPAD(i.id, 8, '0')),
    i.remark = '支付成功系统自动开具（历史订单补齐）',
    i.issued_by = 0,
    i.issued_at = NOW()
WHERE i.status = 'PENDING'
  AND o.status IN ('PAID', 'SHIPPED', 'COMPLETED')
  AND (i.invoice_no IS NULL OR i.invoice_no = '');

-- 1225 复测：商品申诉异常记录指向商品，修复系统拦截页误显示店铺操作
UPDATE risk_exception
SET target_type = 'PRODUCT',
    target_id = CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(detail, 'PRODUCT ', -1), ' ', 1) AS UNSIGNED)
WHERE type = 'APPEAL'
  AND target_type = 'SHOP'
  AND detail LIKE '%PRODUCT %';
