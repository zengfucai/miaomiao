-- V16 店铺员工邀请闭环：记录最近一次邀请时间，7 天未确认自动过期（可重复执行）
DROP PROCEDURE IF EXISTS mm_v16_add_col;
DELIMITER $$
CREATE PROCEDURE mm_v16_add_col(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_def VARCHAR(600))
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

CALL mm_v16_add_col('shop_staff', 'invited_at', 'DATETIME NULL COMMENT ''最近一次邀请时间，用于 7 天确认有效期''');

-- 存量数据回填：没有邀请时间的按创建时间计算，避免重新邀请沿用旧时间
UPDATE shop_staff SET invited_at = created_at WHERE invited_at IS NULL;

DROP PROCEDURE IF EXISTS mm_v16_add_col;
