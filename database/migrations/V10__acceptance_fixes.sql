-- V10 验收修复：登录设备/多角色店员/发票/通知偏好（可重复执行）

ALTER TABLE shop_staff ADD COLUMN extra_role_ids VARCHAR(255) NULL COMMENT '附加店铺角色ID，逗号分隔，支持一人多角色';

ALTER TABLE order_main ADD COLUMN invoice_title VARCHAR(150) NULL COMMENT '发票抬头';
ALTER TABLE order_main ADD COLUMN invoice_tax_no VARCHAR(50) NULL COMMENT '税号';
ALTER TABLE order_main ADD COLUMN invoice_email VARCHAR(120) NULL COMMENT '发票接收邮箱';
ALTER TABLE order_main ADD COLUMN invoice_applied_at DATETIME NULL COMMENT '申请开票时间';

CREATE TABLE IF NOT EXISTS user_notification_setting (
  user_id BIGINT PRIMARY KEY,
  order_enabled TINYINT(1) NOT NULL DEFAULT 1,
  promo_enabled TINYINT(1) NOT NULL DEFAULT 1,
  system_enabled TINYINT(1) NOT NULL DEFAULT 1,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户消息通知偏好';