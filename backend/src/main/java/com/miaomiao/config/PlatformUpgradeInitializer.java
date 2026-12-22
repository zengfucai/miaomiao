package com.miaomiao.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时执行幂等的轻量结构/权限升级，兼容已上线数据库。
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class PlatformUpgradeInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        addColumnIfMissing("recharge_order", "transfer_remark", "VARCHAR(120) NULL COMMENT '用户填写转账备注/流水号（全局唯一核销）'");
        addColumnIfMissing("recharge_order", "approved_amount", "DECIMAL(14,2) NULL COMMENT '管理员实际批准到账金额'");
        addColumnIfMissing("recharge_order", "review_remark", "VARCHAR(255) NULL COMMENT '审核备注'");
        addIndexIfMissing("recharge_order", "uk_recharge_transfer_remark",
                "CREATE UNIQUE INDEX uk_recharge_transfer_remark ON recharge_order(transfer_remark)");

        addColumnIfMissing("shop_staff", "extra_role_ids", "VARCHAR(255) NULL COMMENT '附加店铺角色ID，逗号分隔，支持一人多角色'");
        addColumnIfMissing("order_main", "invoice_title", "VARCHAR(150) NULL COMMENT '发票抬头'");
        addColumnIfMissing("order_main", "invoice_tax_no", "VARCHAR(50) NULL COMMENT '税号'");
        addColumnIfMissing("order_main", "invoice_email", "VARCHAR(120) NULL COMMENT '发票接收邮箱'");
        addColumnIfMissing("order_main", "invoice_applied_at", "DATETIME NULL COMMENT '申请开票时间'");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS user_notification_setting (
                  user_id BIGINT PRIMARY KEY,
                  order_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  promo_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  system_enabled TINYINT(1) NOT NULL DEFAULT 1,
                  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户消息通知偏好'
                """);
        // 同一商家同名店铺唯一（幂等防重），若历史数据已有重复则跳过索引，避免启动失败
        Integer dup = jdbc.queryForObject("""
                SELECT COUNT(*) FROM (SELECT merchant_id, shop_name FROM shop GROUP BY merchant_id, shop_name HAVING COUNT(*) > 1) t
                """, Integer.class);
        if (dup == null || dup == 0) {
            addIndexIfMissing("shop", "uk_shop_merchant_name",
                    "CREATE UNIQUE INDEX uk_shop_merchant_name ON shop(merchant_id, shop_name)");
        }

        // 运营角色收敛为最小权限：不管理用户/角色/系统/财务/钱包/审计
        jdbc.update("""
                DELETE rp FROM sys_role_permission rp
                JOIN sys_role r ON r.id = rp.role_id AND r.code = 'PLATFORM_OPERATOR'
                JOIN sys_permission p ON p.id = rp.permission_id
                WHERE p.code IN ('admin:user:manage','admin:role:manage','admin:system:manage',
                                 'admin:wallet:adjust','admin:finance:manage','admin:audit:view')
                """);

        ensurePermission("admin:wallet:adjust", "喵币人工调整", "admin");
        ensurePermission("admin:order:manage", "后台订单状态管理", "admin");
        ensurePermission("admin:order:refund", "后台强制退款", "admin");
        grantPermission("SUPER_ADMIN", "admin:wallet:adjust");
        grantPermission("SUPER_ADMIN", "admin:order:manage");
        grantPermission("SUPER_ADMIN", "admin:order:refund");
        grantPermission("PLATFORM_OPERATOR", "admin:order:manage");
    }

    private void addColumnIfMissing(String table, String column, String definition) {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, column);
        if (cnt == null || cnt == 0) {
            jdbc.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            log.info("已补充字段 {}.{}", table, column);
        }
    }

    private void addIndexIfMissing(String table, String index, String ddl) {
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?",
                Integer.class, table, index);
        if (cnt == null || cnt == 0) {
            jdbc.execute(ddl);
            log.info("已创建索引 {}.{}", table, index);
        }
    }

    private void ensurePermission(String code, String name, String module) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM sys_permission WHERE code = ?", Long.class, code);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO sys_permission(code, name, module, scope) VALUES(?, ?, ?, 'PLATFORM')",
                    code, name, module);
        }
    }

    private void grantPermission(String roleCode, String permissionCode) {
        List<Long> roleIds = jdbc.queryForList("SELECT id FROM sys_role WHERE code = ?", Long.class, roleCode);
        List<Long> permIds = jdbc.queryForList("SELECT id FROM sys_permission WHERE code = ?", Long.class, permissionCode);
        if (!roleIds.isEmpty() && !permIds.isEmpty()) {
            jdbc.update("INSERT IGNORE INTO sys_role_permission(role_id, permission_id) VALUES(?, ?)",
                    roleIds.get(0), permIds.get(0));
        }
    }
}