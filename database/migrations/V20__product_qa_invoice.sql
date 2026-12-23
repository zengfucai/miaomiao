-- 商品问答（不先审后发，命中敏感词自动隐藏）与订单发票信息（系统自动生成给商家，平台不审）
CREATE TABLE IF NOT EXISTS product_qa (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  spu_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  question VARCHAR(500) NOT NULL,
  answer VARCHAR(1000) NULL,
  answered_by BIGINT NULL,
  answered_at DATETIME NULL,
  hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '问题命中敏感词自动隐藏',
  answer_hidden TINYINT(1) NOT NULL DEFAULT 0 COMMENT '回答命中敏感词自动隐藏',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_qa_spu (spu_id, hidden, created_at),
  KEY idx_qa_shop (shop_id, created_at),
  KEY idx_qa_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品问答';

CREATE TABLE IF NOT EXISTS order_invoice (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  sub_order_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  buyer_user_id BIGINT NOT NULL,
  title VARCHAR(150) NOT NULL,
  tax_no VARCHAR(50) NULL,
  email VARCHAR(120) NULL,
  amount DECIMAL(14,2) NOT NULL DEFAULT 0,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ISSUED',
  invoice_no VARCHAR(80) NULL,
  remark VARCHAR(255) NULL,
  issued_by BIGINT NULL,
  issued_at DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_invoice_sub (sub_order_id),
  KEY idx_invoice_shop (shop_id, status, created_at),
  KEY idx_invoice_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单开票信息';
