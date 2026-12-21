-- =====================================================================
-- 喵喵购物 MiaoMiao Shopping
-- 迁移脚本 V2：阶段 2（商品、库存、运费模板、卡密、分类品牌）
-- 幂等设计：表使用 IF NOT EXISTS，种子数据使用 INSERT IGNORE / ON DUPLICATE KEY
-- =====================================================================

-- 不写死库名：由执行时选择的数据库（DB_NAME / MYSQL_DATABASE）决定。

-- ---------------------------------------------------------------------
-- 分类 / 品牌
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS product_category (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    parent_id       BIGINT       NOT NULL DEFAULT 0 COMMENT '父分类，0 为顶级',
    name            VARCHAR(50)  NOT NULL,
    level           TINYINT      NOT NULL DEFAULT 1 COMMENT '层级：1/2/3',
    sort            INT          NOT NULL DEFAULT 0,
    icon            VARCHAR(255) NULL,
    commission_rate DECIMAL(6,4) NULL COMMENT '分类佣金比例，空则用平台默认',
    status          VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_category_parent (parent_id),
    UNIQUE KEY uk_category_parent_name (parent_id, name)
) ENGINE = InnoDB COMMENT = '商品分类';

CREATE TABLE IF NOT EXISTS product_brand (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(80)  NOT NULL,
    logo_url    VARCHAR(255) NULL,
    description VARCHAR(500) NULL,
    status      VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_brand_name (name)
) ENGINE = InnoDB COMMENT = '商品品牌';

-- ---------------------------------------------------------------------
-- 运费模板（每个店铺独立管理）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS freight_template (
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    shop_id      BIGINT       NOT NULL,
    name         VARCHAR(100) NOT NULL,
    charge_type  VARCHAR(20)  NOT NULL COMMENT 'PIECE-按件 WEIGHT-按重量(克)',
    free_enabled TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否满金额包邮',
    free_amount  DECIMAL(12,2) NULL COMMENT '满多少元包邮',
    status       VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_freight_shop_name (shop_id, name),
    KEY idx_freight_shop (shop_id),
    CONSTRAINT fk_freight_shop FOREIGN KEY (shop_id) REFERENCES shop (id)
) ENGINE = InnoDB COMMENT = '运费模板';

CREATE TABLE IF NOT EXISTS freight_rule (
    id               BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    template_id      BIGINT       NOT NULL,
    region_codes     VARCHAR(500) NOT NULL DEFAULT 'ALL' COMMENT '适用地区编码，逗号分隔；ALL 表示默认全国规则',
    first_unit       INT          NOT NULL COMMENT '首件数量/首重(克)',
    first_price      DECIMAL(10,2) NOT NULL,
    additional_unit  INT          NOT NULL DEFAULT 1 COMMENT '续件数量/续重(克)',
    additional_price DECIMAL(10,2) NOT NULL DEFAULT 0,
    free_enabled     TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '该地区是否包邮',
    sort             INT          NOT NULL DEFAULT 0,
    KEY idx_rule_template (template_id),
    CONSTRAINT fk_rule_template FOREIGN KEY (template_id) REFERENCES freight_template (id)
) ENGINE = InnoDB COMMENT = '运费模板分区规则';

-- ---------------------------------------------------------------------
-- 商品 SPU / SKU / 审核记录
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS product_spu (
    id                    BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    shop_id               BIGINT        NOT NULL,
    merchant_id           BIGINT        NOT NULL COMMENT '冗余经营主体，用于结算归属',
    category_id           BIGINT        NOT NULL,
    brand_id              BIGINT        NULL,
    name                  VARCHAR(150)  NOT NULL,
    subtitle              VARCHAR(255)  NULL,
    main_image            VARCHAR(500)  NULL,
    images                TEXT          NULL COMMENT 'JSON 数组',
    description           TEXT          NULL,
    product_type          VARCHAR(20)   NOT NULL DEFAULT 'PHYSICAL' COMMENT 'PHYSICAL-实体 VIRTUAL-虚拟',
    spec_defs             TEXT          NULL COMMENT 'JSON 规格定义，如 [{"name":"颜色","values":["红","蓝"]}]',
    virtual_delivery_type VARCHAR(20)   NOT NULL DEFAULT 'NONE' COMMENT 'CARD_KEY/REDEEM_CODE/DIGITAL_FILE/MEMBERSHIP/CUSTOM/NONE',
    auto_delivery         TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '虚拟商品是否自动发货',
    virtual_file_url      VARCHAR(500)  NULL COMMENT '数字文件存储标识（非公开直链）',
    freight_template_id   BIGINT        NULL COMMENT '实体商品运费模板（本店铺）',
    weight_grams          INT           NOT NULL DEFAULT 0,
    length_mm             INT           NOT NULL DEFAULT 0,
    width_mm              INT           NOT NULL DEFAULT 0,
    height_mm             INT           NOT NULL DEFAULT 0,
    ship_address          VARCHAR(255)  NULL,
    status                VARCHAR(20)   NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PENDING_REVIEW/APPROVED/ON_SALE/OFF_SALE/REJECTED/FROZEN',
    approved              TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '是否已审核通过（下架后再次上架依据）',
    reject_reason         VARCHAR(255)  NULL,
    sales_count           INT           NOT NULL DEFAULT 0,
    created_by            BIGINT        NULL,
    created_at            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    published_at          DATETIME      NULL,
    KEY idx_spu_shop (shop_id),
    KEY idx_spu_status (status),
    KEY idx_spu_category (category_id),
    KEY idx_spu_brand (brand_id),
    KEY idx_spu_sales (sales_count),
    CONSTRAINT fk_spu_shop FOREIGN KEY (shop_id) REFERENCES shop (id),
    CONSTRAINT fk_spu_category FOREIGN KEY (category_id) REFERENCES product_category (id)
) ENGINE = InnoDB COMMENT = '商品 SPU';

CREATE TABLE IF NOT EXISTS product_sku (
    id             BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    spu_id         BIGINT        NOT NULL,
    sku_code       VARCHAR(64)   NOT NULL COMMENT 'SKU 编码（店铺内唯一）',
    spec_json      VARCHAR(500)  NULL COMMENT '规格值 JSON，如 {"颜色":"红","尺码":"XL"}',
    price          DECIMAL(12,2) NOT NULL,
    original_price DECIMAL(12,2) NULL,
    image_url      VARCHAR(500)  NULL,
    status         VARCHAR(20)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / DISABLED',
    created_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_sku_spu_code (spu_id, sku_code),
    KEY idx_sku_spu (spu_id),
    CONSTRAINT fk_sku_spu FOREIGN KEY (spu_id) REFERENCES product_spu (id)
) ENGINE = InnoDB COMMENT = '商品 SKU';

CREATE TABLE IF NOT EXISTS product_review_record (
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    spu_id       BIGINT       NOT NULL,
    action       VARCHAR(30)  NOT NULL COMMENT 'SUBMIT/APPROVE/REJECT/ON_SALE/OFF_SALE/FREEZE/UNFREEZE',
    operator_id  BIGINT       NULL,
    operator_name VARCHAR(60) NULL,
    reason       VARCHAR(255) NULL,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_review_spu (spu_id),
    CONSTRAINT fk_review_spu FOREIGN KEY (spu_id) REFERENCES product_spu (id)
) ENGINE = InnoDB COMMENT = '商品审核/状态变更记录';

-- ---------------------------------------------------------------------
-- 库存（可售 / 预占 / 已售 / 冻结）+ 流水 + 预占单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sku_inventory (
    sku_id      BIGINT      NOT NULL PRIMARY KEY,
    available   INT         NOT NULL DEFAULT 0 COMMENT '可售库存',
    reserved    INT         NOT NULL DEFAULT 0 COMMENT '预占库存',
    sold        INT         NOT NULL DEFAULT 0 COMMENT '已售库存',
    frozen      INT         NOT NULL DEFAULT 0 COMMENT '冻结库存',
    updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT chk_inv_available CHECK (available >= 0),
    CONSTRAINT chk_inv_reserved CHECK (reserved >= 0),
    CONSTRAINT chk_inv_sold CHECK (sold >= 0),
    CONSTRAINT chk_inv_frozen CHECK (frozen >= 0),
    CONSTRAINT fk_inv_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id)
) ENGINE = InnoDB COMMENT = 'SKU 库存（四类数量）';

CREATE TABLE IF NOT EXISTS inventory_flow (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sku_id          BIGINT       NOT NULL,
    type            VARCHAR(30)  NOT NULL COMMENT 'INBOUND/ADJUST/RESERVE/CONFIRM/RELEASE/REFUND_RESTORE/FREEZE/UNFREEZE',
    delta_available INT          NOT NULL DEFAULT 0,
    delta_reserved  INT          NOT NULL DEFAULT 0,
    delta_sold      INT          NOT NULL DEFAULT 0,
    delta_frozen    INT          NOT NULL DEFAULT 0,
    after_available INT          NOT NULL,
    after_reserved  INT          NOT NULL,
    after_sold      INT          NOT NULL,
    after_frozen    INT          NOT NULL,
    ref_type        VARCHAR(30)  NULL COMMENT '关联单据类型，如 ORDER/ADJUST',
    ref_id          BIGINT       NULL,
    remark          VARCHAR(255) NULL,
    operator_id     BIGINT       NULL,
    created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_flow_sku (sku_id),
    KEY idx_flow_time (created_at),
    CONSTRAINT fk_flow_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id)
) ENGINE = InnoDB COMMENT = '库存流水（只增不改）';

CREATE TABLE IF NOT EXISTS inventory_reservation (
    id          BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sku_id      BIGINT      NOT NULL,
    quantity    INT         NOT NULL,
    ref_type    VARCHAR(30) NOT NULL DEFAULT 'ORDER',
    ref_id      BIGINT      NOT NULL COMMENT '业务单据ID（订单/子订单）',
    status      VARCHAR(20) NOT NULL DEFAULT 'RESERVED' COMMENT 'RESERVED / CONFIRMED / RELEASED',
    expire_at   DATETIME    NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_reservation_ref (sku_id, ref_type, ref_id),
    KEY idx_reservation_ref (ref_type, ref_id),
    KEY idx_reservation_expire (status, expire_at),
    CONSTRAINT fk_reservation_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id)
) ENGINE = InnoDB COMMENT = '库存预占记录（幂等键：sku_id + ref_type + ref_id）';

-- ---------------------------------------------------------------------
-- 虚拟商品卡密库存
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS card_key (
    id           BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    spu_id       BIGINT        NOT NULL,
    sku_id       BIGINT        NOT NULL,
    card_hash    CHAR(64)      NOT NULL COMMENT '卡密内容 SHA-256，防止重复导入',
    card_content VARCHAR(1000) NOT NULL COMMENT '卡密内容',
    status       VARCHAR(20)   NOT NULL DEFAULT 'AVAILABLE' COMMENT 'AVAILABLE/LOCKED/USED/VOID',
    ref_type     VARCHAR(30)   NULL COMMENT '使用关联单据类型',
    ref_id       BIGINT        NULL,
    used_at      DATETIME      NULL,
    created_by   BIGINT        NULL,
    created_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_card_sku_hash (sku_id, card_hash),
    KEY idx_card_sku_status (sku_id, status),
    CONSTRAINT fk_card_spu FOREIGN KEY (spu_id) REFERENCES product_spu (id),
    CONSTRAINT fk_card_sku FOREIGN KEY (sku_id) REFERENCES product_sku (id)
) ENGINE = InnoDB COMMENT = '虚拟商品卡密库存';

-- =====================================================================
-- 权限与分类种子数据
-- =====================================================================
INSERT INTO sys_permission (code, name, module, scope) VALUES
    ('admin:category:manage', '分类管理',       'admin', 'PLATFORM'),
    ('admin:brand:manage',    '品牌管理',       'admin', 'PLATFORM'),
    ('admin:product:review',  '商品审核',       'admin', 'PLATFORM'),
    ('admin:product:manage',  '自营商品管理',   'admin', 'PLATFORM')
ON DUPLICATE KEY UPDATE name = VALUES(name), module = VALUES(module), scope = VALUES(scope);

INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p ON p.scope = 'PLATFORM' WHERE r.code = 'SUPER_ADMIN';

INSERT IGNORE INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id FROM sys_role r JOIN sys_permission p
    ON p.code IN ('admin:category:manage','admin:brand:manage','admin:product:review','admin:product:manage')
WHERE r.code = 'PLATFORM_OPERATOR';

-- 顶级分类种子（幂等）
INSERT IGNORE INTO product_category (id, parent_id, name, level, sort) VALUES
    (1, 0, '数码电器', 1, 1),
    (2, 0, '服饰鞋包', 1, 2),
    (3, 0, '家居生活', 1, 3),
    (4, 0, '食品生鲜', 1, 4),
    (5, 0, '虚拟商品', 1, 5);

INSERT IGNORE INTO product_category (id, parent_id, name, level, sort) VALUES
    (101, 1, '手机', 2, 1),
    (102, 1, '电脑配件', 2, 2),
    (201, 2, '男装', 2, 1),
    (202, 2, '女装', 2, 2),
    (301, 3, '日用百货', 2, 1),
    (401, 4, '休闲零食', 2, 1),
    (501, 5, '会员权益', 2, 1),
    (502, 5, '卡密兑换', 2, 2),
    (503, 5, '数字资料', 2, 3);

INSERT INTO schema_migration (version, description) VALUES
    ('V2__catalog_inventory_shipping', '阶段2 商品/库存/运费模板/卡密/分类品牌')
ON DUPLICATE KEY UPDATE description = VALUES(description);