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