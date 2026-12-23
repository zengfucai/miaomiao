-- 2026-12 自动审核 / 监管改造：异常清单、违规、申诉、状态日志、商品改版、举报、敏感词
-- 列级升级由 PlatformUpgradeInitializer 幂等补齐；本脚本负责表结构与敏感词初始化。
CREATE TABLE IF NOT EXISTS risk_exception (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  type VARCHAR(30) NOT NULL,
  level VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
  title VARCHAR(200) NOT NULL,
  detail TEXT NULL,
  target_type VARCHAR(30) NULL,
  target_id BIGINT NULL,
  shop_id BIGINT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
  action VARCHAR(30) NULL,
  resolution VARCHAR(500) NULL,
  handled_by BIGINT NULL,
  handled_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_risk_exception_status (status, created_at),
  KEY idx_risk_exception_shop (shop_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统拦截与监管异常清单';

CREATE TABLE IF NOT EXISTS merchant_violation (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  shop_id BIGINT NOT NULL,
  type VARCHAR(40) NOT NULL,
  target_type VARCHAR(30) NULL,
  target_id BIGINT NULL,
  reason VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_violation_shop (shop_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家违规记录';

CREATE TABLE IF NOT EXISTS merchant_appeal (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  shop_id BIGINT NOT NULL,
  target_type VARCHAR(30) NOT NULL,
  target_id BIGINT NULL,
  reason VARCHAR(1000) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  result VARCHAR(500) NULL,
  handled_by BIGINT NULL,
  handled_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_appeal_shop (shop_id, created_at),
  KEY idx_appeal_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家申诉';

CREATE TABLE IF NOT EXISTS shop_status_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  shop_id BIGINT NOT NULL,
  from_status VARCHAR(20) NULL,
  to_status VARCHAR(20) NOT NULL,
  reason VARCHAR(500) NULL,
  operator_id BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_shop_status_log (shop_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='店铺状态变更日志';

CREATE TABLE IF NOT EXISTS product_revision (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  spu_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  new_name VARCHAR(200) NULL,
  new_subtitle VARCHAR(300) NULL,
  new_main_image VARCHAR(500) NULL,
  new_images TEXT NULL,
  new_category_id BIGINT NULL,
  new_brand_id BIGINT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  reason VARCHAR(500) NULL,
  submitted_by BIGINT NULL,
  reviewed_by BIGINT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  reviewed_at DATETIME NULL,
  KEY idx_revision_spu (spu_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='已上架商品重要信息改版，旧版继续销售';

CREATE TABLE IF NOT EXISTS product_report (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  target_type VARCHAR(20) NOT NULL,
  target_id BIGINT NOT NULL,
  shop_id BIGINT NULL,
  user_id BIGINT NOT NULL,
  reason VARCHAR(50) NOT NULL,
  detail VARCHAR(1000) NULL,
  evidence VARCHAR(1000) NULL,
  risk_level VARCHAR(10) NOT NULL DEFAULT 'MEDIUM',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_report_target (target_type, target_id),
  KEY idx_report_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品/店铺举报';

CREATE TABLE IF NOT EXISTS sensitive_word (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  word VARCHAR(60) NOT NULL,
  category VARCHAR(30) NOT NULL DEFAULT 'GENERAL',
  enabled TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_sensitive_word (word)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='敏感词库';

INSERT IGNORE INTO sensitive_word(word, category) VALUES
('违禁','PROHIBITED'),('毒品','PROHIBITED'),('冰毒','PROHIBITED'),('海洛因','PROHIBITED'),
('大麻','PROHIBITED'),('枪支','PROHIBITED'),('弹药','PROHIBITED'),('炸药','PROHIBITED'),
('雷管','PROHIBITED'),('仿真枪','PROHIBITED'),('管制刀具','PROHIBITED'),('假币','PROHIBITED'),
('假钞','PROHIBITED'),('假证','PROHIBITED'),('办证','PROHIBITED'),('代开发票','PROHIBITED'),
('赌博','PROHIBITED'),('博彩','PROHIBITED'),('洗钱','PROHIBITED'),('诈骗','PROHIBITED'),
('传销','PROHIBITED'),('淫秽','PROHIBITED'),('色情','PROHIBITED'),('招嫖','PROHIBITED'),
('卖淫','PROHIBITED'),('裸聊','PROHIBITED'),('迷药','PROHIBITED'),('窃听器','PROHIBITED'),
('黑客','PROHIBITED'),('木马','PROHIBITED'),('刷单','PROHIBITED'),('代孕','PROHIBITED'),
('器官买卖','PROHIBITED'),('高利贷','PROHIBITED'),('处方药','RESTRICTED');

-- 历史空白资质申请不再进入待审队列
UPDATE merchant_application
SET status = 'REJECTED', reject_reason = '资质材料为空，系统自动驳回，请补充后重新提交', reviewed_at = NOW()
WHERE status = 'PENDING' AND (license_image IS NULL OR license_image = '');
