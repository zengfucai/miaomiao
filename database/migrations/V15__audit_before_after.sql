-- 审计日志补充变更前后值（幂等：每次部署都会重跑全部迁移脚本）
SET @has_before := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'audit_log' AND COLUMN_NAME = 'before_value'
);
SET @sql := IF(@has_before = 0,
    'ALTER TABLE audit_log ADD COLUMN before_value VARCHAR(1000) NULL COMMENT ''变更前值'' AFTER detail',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_after := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'audit_log' AND COLUMN_NAME = 'after_value'
);
SET @sql := IF(@has_after = 0,
    'ALTER TABLE audit_log ADD COLUMN after_value VARCHAR(1000) NULL COMMENT ''变更后值'' AFTER before_value',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
