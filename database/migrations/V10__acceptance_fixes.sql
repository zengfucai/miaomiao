-- V10 验收修复：登录设备/多角色店员/发票/通知偏好（可重复执行）

DROP PROCEDURE IF EXISTS mm_v10_add_col;
DELIMITER $$
CREATE PROCEDURE mm_v10_add_col(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_def VARCHAR(600))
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

CALL mm_v10_add_col('shop_staff', 'extra_role_ids', 'VARCHAR(255) NULL COMMENT ''附加店铺角色ID，逗号分隔，支持一人多角色''');
CALL mm_v10_add_col('order_main', 'invoice_title', 'VARCHAR(150) NULL COMMENT ''发票抬头''');
CALL mm_v10_add_col('order_main', 'invoice_tax_no', 'VARCHAR(50) NULL COMMENT ''税号''');
CALL mm_v10_add_col('order_main', 'invoice_email', 'VARCHAR(120) NULL COMMENT ''发票接收邮箱''');
CALL mm_v10_add_col('order_main', 'invoice_applied_at', 'DATETIME NULL COMMENT ''申请开票时间''');
DROP PROCEDURE IF EXISTS mm_v10_add_col;

CREATE TABLE IF NOT EXISTS user_notification_setting (
  user_id BIGINT PRIMARY KEY,
  order_enabled TINYINT(1) NOT NULL DEFAULT 1,
  promo_enabled TINYINT(1) NOT NULL DEFAULT 1,
  system_enabled TINYINT(1) NOT NULL DEFAULT 1,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户消息通知偏好';
