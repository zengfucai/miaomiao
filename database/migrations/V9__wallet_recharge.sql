-- =====================================================================
-- 喵喵购物 V9：喵币钱包、充值单、流水（独立迁移文件，可重复执行，不清数据）
-- 库名不写死：由执行时选择的数据库（application.yml DB_NAME / docker-compose MYSQL_DATABASE，默认 miaomiao）决定
-- 金额统一 DECIMAL(14,2)，1 喵币 = 1 元
-- 执行顺序：V1 ~ V8 之后执行本文件
-- =====================================================================

-- 1. 用户钱包（user_id 即喵币账号）
CREATE TABLE IF NOT EXISTS user_wallet (
    user_id    BIGINT        NOT NULL PRIMARY KEY COMMENT '用户 ID（账号即喵币账号）',
    balance    DECIMAL(14,2) NOT NULL DEFAULT 0.00 COMMENT '喵币余额（1 喵币 = 1 元）',
    version    INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_wallet_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE,
    CONSTRAINT chk_wallet_balance CHECK (balance >= 0)
) ENGINE = InnoDB COMMENT = '用户喵币钱包';

-- 2. 充值单
-- 状态：PENDING_TRANSFER-待转账 WAITING_REVIEW-待审核 APPROVED-已通过 REJECTED-已驳回 CANCELLED-已取消
CREATE TABLE IF NOT EXISTS recharge_order (
    id              BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recharge_no     VARCHAR(48)   NOT NULL COMMENT '充值单号（唯一）',
    user_id         BIGINT        NOT NULL COMMENT '用户 ID',
    amount          DECIMAL(14,2) NOT NULL COMMENT '充值金额（元 / 喵币）',
    status          VARCHAR(30)   NOT NULL DEFAULT 'PENDING_TRANSFER'
                    COMMENT 'PENDING_TRANSFER-待转账 WAITING_REVIEW-待审核 APPROVED-已通过 REJECTED-已驳回 CANCELLED-已取消',
    transfer_amount DECIMAL(14,2) NULL COMMENT '用户填写的实际转账金额',
    transfer_time   DATETIME      NULL COMMENT '用户填写的实际转账时间',
    reject_reason   VARCHAR(255)  NULL COMMENT '驳回原因（用户可见）',
    created_at      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at     DATETIME      NULL COMMENT '审核/取消时间',
    reviewer        BIGINT        NULL COMMENT '审核人（管理员 user_id）',
    UNIQUE KEY uk_recharge_no (recharge_no),
    KEY idx_recharge_user (user_id, created_at),
    KEY idx_recharge_status (status, created_at),
    CONSTRAINT fk_recharge_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT chk_recharge_amount CHECK (amount > 0)
) ENGINE = InnoDB COMMENT = '喵币充值单（转账后人工审核）';

-- 3. 钱包流水
CREATE TABLE IF NOT EXISTS wallet_record (
    id            BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT        NOT NULL COMMENT '用户 ID',
    type          VARCHAR(20)   NOT NULL COMMENT 'RECHARGE-充值 CONSUME-消费 REFUND-退款',
    amount        DECIMAL(14,2) NOT NULL COMMENT '变动金额（正数）',
    balance_after DECIMAL(14,2) NOT NULL COMMENT '变动后余额',
    related_no    VARCHAR(60)   NOT NULL COMMENT '关联单号（充值单号/订单号/退款单号）',
    remark        VARCHAR(255)  NULL COMMENT '备注',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_wallet_record_related_type (related_no, type),
    KEY idx_wallet_record_user (user_id, created_at),
    CONSTRAINT fk_wallet_record_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '喵币账户流水';

-- 4. 兼容旧版 V9（已建过旧表时幂等补列 / 补唯一索引）
SET @mm_db := DATABASE();

SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'recharge_order' AND COLUMN_NAME = 'transfer_amount') = 0,
    'ALTER TABLE recharge_order ADD COLUMN transfer_amount DECIMAL(14,2) NULL COMMENT ''用户填写的实际转账金额'' AFTER amount',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;

SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'recharge_order' AND COLUMN_NAME = 'transfer_time') = 0,
    'ALTER TABLE recharge_order ADD COLUMN transfer_time DATETIME NULL COMMENT ''用户填写的实际转账时间'' AFTER transfer_amount',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;

SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'recharge_order' AND COLUMN_NAME = 'reject_reason') = 0,
    'ALTER TABLE recharge_order ADD COLUMN reject_reason VARCHAR(255) NULL COMMENT ''驳回原因（用户可见）'' AFTER transfer_time',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;

SET @mm_sql := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = @mm_db AND TABLE_NAME = 'wallet_record' AND INDEX_NAME = 'uk_wallet_record_related_type') = 0,
    'ALTER TABLE wallet_record ADD UNIQUE KEY uk_wallet_record_related_type (related_no, type)',
    'SELECT 1');
PREPARE mm_stmt FROM @mm_sql; EXECUTE mm_stmt; DEALLOCATE PREPARE mm_stmt;

-- 5. 老用户补钱包：每个已有用户一条，余额 0，重复执行不覆盖已有余额
INSERT IGNORE INTO user_wallet (user_id, balance, version)
SELECT id, 0.00, 0 FROM sys_user;

-- 6. 迁移记录
INSERT INTO schema_migration (version, description) VALUES
    ('V9__wallet_recharge', '喵币钱包：余额/充值单/审核/流水，支持喵币支付与退款退回钱包')
ON DUPLICATE KEY UPDATE description = VALUES(description);