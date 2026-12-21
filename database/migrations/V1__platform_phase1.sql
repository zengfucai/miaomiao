-- =====================================================================
-- 喵喵购物 MiaoMiao Shopping
-- 迁移脚本 V1：平台基础 + 阶段 1（用户与权限体系）
-- 说明：
--   1. 使用独立新库 miaomiao，不修改、不删除原 ministock 库。
--   2. 原股票业务表（stocks/positions/trade_*/accounts/fund_records）不再迁移。
--   3. 金额字段统一使用 DECIMAL，后续交易阶段启用。
--   4. 执行方式：mysql -uroot -p < V1__platform_phase1.sql
-- =====================================================================

CREATE DATABASE IF NOT EXISTS miaomiao
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE miaomiao;

-- ---------------------------------------------------------------------
-- 迁移记录
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS schema_migration (
    version      VARCHAR(50)  NOT NULL PRIMARY KEY,
    description  VARCHAR(255) NOT NULL,
    applied_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE = InnoDB;

-- ---------------------------------------------------------------------
-- 用户
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username    VARCHAR(50)  NOT NULL COMMENT '登录用户名',
    password    VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    nickname    VARCHAR(50)  NULL     COMMENT '昵称',
    phone       VARCHAR(20)  NULL     COMMENT '手机号',
    email       VARCHAR(100) NULL     COMMENT '邮箱',
    status      VARCHAR(20)  NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL-正常 DISABLED-禁用',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_username (username),
    KEY idx_user_phone (phone)
) ENGINE = InnoDB COMMENT = '统一账号';

-- ---------------------------------------------------------------------
-- 角色 / 权限 / RBAC
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_role (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL COMMENT '角色编码',
    name        VARCHAR(50)  NOT NULL COMMENT '角色名称',
    scope       VARCHAR(20)  NOT NULL COMMENT 'PLATFORM-平台 SHOP-店铺 MEMBER-会员身份',
    description VARCHAR(255) NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_role_code (code)
) ENGINE = InnoDB COMMENT = '角色';

CREATE TABLE IF NOT EXISTS sys_permission (
    id      BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code    VARCHAR(80) NOT NULL COMMENT '权限编码',
    name    VARCHAR(80) NOT NULL COMMENT '权限名称',
    module  VARCHAR(40) NOT NULL COMMENT '所属模块',
    scope   VARCHAR(20) NOT NULL COMMENT 'PLATFORM / SHOP',
    UNIQUE KEY uk_permission_code (code)
) ENGINE = InnoDB COMMENT = '权限项';

CREATE TABLE IF NOT EXISTS sys_role_permission (
    role_id       BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_rp_role FOREIGN KEY (role_id) REFERENCES sys_role (id),
    CONSTRAINT fk_rp_permission FOREIGN KEY (permission_id) REFERENCES sys_permission (id)
) ENGINE = InnoDB COMMENT = '角色权限关联';

-- 用户角色：平台角色 scope_type=PLATFORM scope_id=0；会员身份 scope_type=MEMBER scope_id=0；
-- 店铺角色由 shop_staff 维护（避免双写不一致），本表不保存 scope_type=SHOP。
CREATE TABLE IF NOT EXISTS sys_user_role (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT      NOT NULL,
    role_id     BIGINT      NOT NULL,
    scope_type  VARCHAR(20) NOT NULL COMMENT 'PLATFORM / MEMBER',
    scope_id    BIGINT      NOT NULL DEFAULT 0,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_role_scope (user_id, role_id, scope_type, scope_id),
    CONSTRAINT fk_ur_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_ur_role FOREIGN KEY (role_id) REFERENCES sys_role (id)
) ENGINE = InnoDB COMMENT = '用户平台/会员角色';

-- ---------------------------------------------------------------------
-- 商家主体与入驻申请
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS merchant_application (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT       NOT NULL COMMENT '申请人',
    merchant_name   VARCHAR(100) NOT NULL COMMENT '商家名称',
    merchant_type   VARCHAR(20)  NOT NULL DEFAULT 'INDIVIDUAL' COMMENT 'ENTERPRISE-企业 INDIVIDUAL-个体/个人',
    contact_name    VARCHAR(50)  NOT NULL COMMENT '联系人',
    contact_phone   VARCHAR(20)  NOT NULL COMMENT '联系电话',
    license_no      VARCHAR(64)  NULL     COMMENT '营业执照号/身份证明号',
    license_image   VARCHAR(255) NULL     COMMENT '资质图片地址',
    description     VARCHAR(500) NULL     COMMENT '经营范围说明',
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待审核 APPROVED-通过 REJECTED-驳回',
    reject_reason   VARCHAR(255) NULL,
    reviewed_by     BIGINT       NULL,
    reviewed_at     DATETIME     NULL,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_ma_user (user_id),
    KEY idx_ma_status (status),
    CONSTRAINT fk_ma_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
) ENGINE = InnoDB COMMENT = '商家入驻申请';

CREATE TABLE IF NOT EXISTS merchant (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT       NULL     COMMENT '负责人；平台自营商家为 NULL',
    merchant_name   VARCHAR(100) NOT NULL COMMENT '商家名称',
    merchant_type   VARCHAR(20)  NOT NULL DEFAULT 'INDIVIDUAL' COMMENT 'ENTERPRISE / INDIVIDUAL / SELF',
    contact_name    VARCHAR(50)  NULL,
    contact_phone   VARCHAR(20)  NULL,
    license_no      VARCHAR(64)  NULL,
    license_image   VARCHAR(255) NULL,
    description     VARCHAR(500) NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL-正常 DISABLED-停用 FROZEN-冻结',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_merchant_user (user_id),
    KEY idx_merchant_status (status)
) ENGINE = InnoDB COMMENT = '商家主体';

-- ---------------------------------------------------------------------
-- 店铺与店铺员工
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shop (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    merchant_id   BIGINT       NOT NULL COMMENT '所属商家主体',
    shop_name     VARCHAR(100) NOT NULL COMMENT '店铺名称',
    logo_url      VARCHAR(255) NULL,
    banner_url    VARCHAR(255) NULL,
    announcement  VARCHAR(500) NULL COMMENT '店铺公告',
    description   VARCHAR(1000) NULL,
    shop_type     VARCHAR(20)  NOT NULL DEFAULT 'THIRD_PARTY' COMMENT 'THIRD_PARTY-第三方 SELF-平台自营',
    status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待审核 OPEN-正常营业 REJECTED-驳回 CLOSED-已关闭 SUSPENDED-平台暂停',
    reject_reason VARCHAR(255) NULL,
    reviewed_by   BIGINT       NULL,
    reviewed_at   DATETIME     NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_shop_merchant (merchant_id),
    KEY idx_shop_status (status),
    CONSTRAINT fk_shop_merchant FOREIGN KEY (merchant_id) REFERENCES merchant (id)
) ENGINE = InnoDB COMMENT = '店铺';

CREATE TABLE IF NOT EXISTS shop_staff (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    shop_id     BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL,
    role_id     BIGINT      NOT NULL COMMENT '店铺角色（sys_role.scope = SHOP）',
    title       VARCHAR(50) NULL     COMMENT '岗位名称',
    status      VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE-在职 REMOVED-已移除',
    invited_by  BIGINT      NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_shop_staff (shop_id, user_id),
    KEY idx_staff_user (user_id),
    CONSTRAINT fk_staff_shop FOREIGN KEY (shop_id) REFERENCES shop (id),
    CONSTRAINT fk_staff_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_staff_role FOREIGN KEY (role_id) REFERENCES sys_role (id)
) ENGINE = InnoDB COMMENT = '店铺员工（RBAC 授权范围 = 店铺）';

-- ---------------------------------------------------------------------
-- 系统配置 / 日志
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS system_config (
    config_key   VARCHAR(80)  NOT NULL PRIMARY KEY,
    config_value VARCHAR(500) NOT NULL,
    description  VARCHAR(255) NULL,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE = InnoDB COMMENT = '系统配置';

CREATE TABLE IF NOT EXISTS sys_login_log (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT      NULL,
    username    VARCHAR(50) NOT NULL,
    ip          VARCHAR(64) NULL,
    user_agent  VARCHAR(255) NULL,
    success     TINYINT(1)  NOT NULL DEFAULT 1,
    fail_reason VARCHAR(255) NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_login_user (user_id),
    KEY idx_login_time (created_at)
) ENGINE = InnoDB COMMENT = '登录日志';

CREATE TABLE IF NOT EXISTS audit_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    operator_id   BIGINT       NULL,
    operator_name VARCHAR(50)  NULL,
    action        VARCHAR(80)  NOT NULL COMMENT '动作编码',
    target_type   VARCHAR(50)  NULL,
    target_id     VARCHAR(64)  NULL,
    detail        VARCHAR(1000) NULL,
    ip            VARCHAR(64)  NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_audit_operator (operator_id),
    KEY idx_audit_time (created_at)
) ENGINE = InnoDB COMMENT = '操作审计日志';

-- =====================================================================
-- 初始化数据（幂等）
-- =====================================================================

INSERT INTO sys_role (code, name, scope, description) VALUES
    ('SUPER_ADMIN',       '超级管理员',   'PLATFORM', '全平台最高管理权限'),
    ('PLATFORM_OPERATOR', '平台运营',     'PLATFORM', '用户、商家、店铺、商品等内容与运营管理'),
    ('PLATFORM_FINANCE',  '平台财务',     'PLATFORM', '支付核实、退款、结算、提现审核与对账'),
    ('SHOP_OWNER',        '店铺负责人',   'SHOP',     '店铺全部权限'),
    ('SHOP_PRODUCT',      '商品运营',     'SHOP',     '商品与库存管理'),
    ('SHOP_ORDER',        '订单履约',     'SHOP',     '订单、发货、售后与客服'),
    ('SHOP_FINANCE',      '店铺财务',     'SHOP',     '财务查看与提现等资金操作'),
    ('SHOP_SERVICE',      '客服',         'SHOP',     '客服接待与消息处理'),
    ('BUYER',             '买家',         'MEMBER',   '买家购物身份'),
    ('MERCHANT',          '商家',         'MEMBER',   '商家经营身份（审核通过后授予）')
ON DUPLICATE KEY UPDATE name = VALUES(name), scope = VALUES(scope), description = VALUES(description);

INSERT INTO sys_permission (code, name, module, scope) VALUES
    ('admin:overview:view',   '数据总览',         'admin', 'PLATFORM'),
    ('admin:user:manage',     '用户管理',         'admin', 'PLATFORM'),
    ('admin:merchant:review', '商家入驻审核',     'admin', 'PLATFORM'),
    ('admin:shop:manage',     '店铺管理',         'admin', 'PLATFORM'),
    ('admin:role:manage',     '角色权限管理',     'admin', 'PLATFORM'),
    ('admin:finance:manage',  '财务与提现管理',   'admin', 'PLATFORM'),
    ('admin:audit:view',      '操作日志查看',     'admin', 'PLATFORM'),
    ('admin:system:manage',   '系统配置管理',     'admin', 'PLATFORM'),
    ('shop:product:manage',   '商品管理',         'shop',  'SHOP'),
    ('shop:inventory:manage', '库存管理',         'shop',  'SHOP'),
    ('shop:order:manage',     '订单管理',         'shop',  'SHOP'),
    ('shop:ship:manage',      '发货管理',         'shop',  'SHOP'),
    ('shop:aftersale:manage', '售后管理',         'shop',  'SHOP'),
    ('shop:service:manage',   '客服管理',         'shop',  'SHOP'),
    ('shop:finance:view',     '财务查看',         'shop',  'SHOP'),
    ('shop:finance:operate',  '财务操作',         'shop',  'SHOP'),
    ('shop:setting:manage',   '店铺设置',         'shop',  'SHOP'),
    ('shop:staff:manage',     '员工管理',         'shop',  'SHOP')
ON DUPLICATE KEY UPDATE name = VALUES(name), module = VALUES(module), scope = VALUES(scope);

-- 超级管理员：全部平台权限
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.scope = 'PLATFORM' WHERE r.code = 'SUPER_ADMIN';

-- 平台运营
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN
    ('admin:overview:view','admin:user:manage','admin:merchant:review','admin:shop:manage','admin:audit:view')
WHERE r.code = 'PLATFORM_OPERATOR';

-- 平台财务
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN
    ('admin:overview:view','admin:finance:manage','admin:audit:view')
WHERE r.code = 'PLATFORM_FINANCE';

-- 店铺负责人：全部店铺权限
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.scope = 'SHOP' WHERE r.code = 'SHOP_OWNER';

-- 商品运营
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('shop:product:manage','shop:inventory:manage')
WHERE r.code = 'SHOP_PRODUCT';

-- 订单履约
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('shop:order:manage','shop:ship:manage','shop:aftersale:manage','shop:service:manage')
WHERE r.code = 'SHOP_ORDER';

-- 店铺财务
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('shop:finance:view','shop:finance:operate')
WHERE r.code = 'SHOP_FINANCE';

-- 客服
INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.code IN ('shop:service:manage')
WHERE r.code = 'SHOP_SERVICE';

-- 平台自营商家主体（user_id 为 NULL）
INSERT INTO merchant (user_id, merchant_name, merchant_type, contact_name, contact_phone, description, status)
SELECT NULL, '喵喵购物自营', 'SELF', '平台自营', NULL, '平台自营经营主体', 'NORMAL'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM merchant WHERE merchant_type = 'SELF');

-- 平台自营店铺
INSERT INTO shop (merchant_id, shop_name, shop_type, status, description)
SELECT m.id, '喵喵购物自营店', 'SELF', 'OPEN', '平台自营官方店铺'
FROM merchant m
WHERE m.merchant_type = 'SELF'
  AND NOT EXISTS (SELECT 1 FROM shop s WHERE s.shop_type = 'SELF');

-- 系统配置默认值
INSERT IGNORE INTO system_config (config_key, config_value, description) VALUES
    ('site.name', '喵喵购物', '站点名称'),
    ('site.name_en', 'MiaoMiao Shopping', '站点英文名称'),
    ('order.auto_confirm_days', '7', '自动确认收货天数'),
    ('order.pay_timeout_minutes', '30', '订单支付超时分钟数'),
    ('platform.commission_rate', '0.05', '平台默认佣金比例');

INSERT INTO schema_migration (version, description) VALUES
    ('V1__platform_phase1', '平台基础 + 阶段1 用户与权限体系')
ON DUPLICATE KEY UPDATE description = VALUES(description);