package com.miaomiao.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 客服会话归属店铺的结构升级：会话键 + 逐用户已读游标 + 商品/订单卡片上下文。
 * 幂等执行，兼容已上线数据库。
 */
@Slf4j
@Component
@Order(3)
@RequiredArgsConstructor
public class ChatUpgradeInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        addColumnIfMissing("chat_message", "conversation_key", "VARCHAR(80) NULL COMMENT '会话键：SHOP:店铺:买家 / PLATFORM:买家 / DM:小:大'");
        addColumnIfMissing("chat_message", "context_type", "VARCHAR(20) NULL COMMENT '商品/订单上下文类型 PRODUCT/ORDER'");
        addColumnIfMissing("chat_message", "context_id", "BIGINT NULL COMMENT '商品/订单上下文ID'");
        addColumnIfMissing("chat_message", "context_json", "TEXT NULL COMMENT '卡片快照，避免商品改价/订单变更后历史卡片失真'");
        addColumnIfMissing("chat_message", "sender_role", "VARCHAR(20) NULL COMMENT '发送方角色 BUYER/SHOP/PLATFORM'");
        addColumnIfMissing("chat_message", "risk_warning", "VARCHAR(255) NULL COMMENT '站外交易风险提醒'");
        addIndexIfMissing("chat_message", "idx_chat_conversation",
                "CREATE INDEX idx_chat_conversation ON chat_message(conversation_key, id)");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS chat_conversation_read (
                  user_id BIGINT NOT NULL,
                  conversation_key VARCHAR(80) NOT NULL,
                  last_read_id BIGINT NOT NULL DEFAULT 0,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  PRIMARY KEY (user_id, conversation_key)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客服会话逐用户已读游标'
                """);
        alignReadTableCollation();
        backfill();
    }


    /** 已读表必须与 chat_message.conversation_key 同排序规则，否则 JOIN 会报 collation 混用 */
    private void alignReadTableCollation() {
        try {
            String collation = jdbc.queryForObject("""
                    SELECT TABLE_COLLATION FROM information_schema.TABLES
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chat_message'
                    """, String.class);
            if (collation != null && !collation.isBlank()) {
                jdbc.execute("ALTER TABLE chat_conversation_read CONVERT TO CHARACTER SET utf8mb4 COLLATE " + collation);
            }
        } catch (Exception e) {
            log.warn("对齐已读表排序规则失败：{}", e.getMessage());
        }
    }

    private void backfill() {
        int shopRows = jdbc.update("""
                UPDATE chat_message m
                JOIN shop s ON s.id = m.shop_id
                JOIN merchant me ON me.id = s.merchant_id
                LEFT JOIN shop_staff ss ON ss.shop_id = m.shop_id AND ss.user_id = m.sender_id AND ss.status = 'ACTIVE'
                SET m.conversation_key = CONCAT('SHOP:', m.shop_id, ':',
                        CASE WHEN m.sender_id = me.user_id OR ss.id IS NOT NULL THEN m.receiver_id ELSE m.sender_id END),
                    m.sender_role = CASE WHEN m.sender_id = me.user_id OR ss.id IS NOT NULL THEN 'SHOP' ELSE 'BUYER' END
                WHERE m.shop_id IS NOT NULL AND (m.conversation_key IS NULL OR m.conversation_key = '')
                """);
        int platformRows = jdbc.update("""
                UPDATE chat_message m
                LEFT JOIN (SELECT DISTINCT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                           WHERE r.scope = 'PLATFORM') ps ON ps.user_id = m.sender_id
                LEFT JOIN (SELECT DISTINCT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                           WHERE r.scope = 'PLATFORM') pr ON pr.user_id = m.receiver_id
                SET m.conversation_key = CONCAT('PLATFORM:',
                        CASE WHEN ps.user_id IS NOT NULL THEN m.receiver_id ELSE m.sender_id END),
                    m.sender_role = CASE WHEN ps.user_id IS NOT NULL THEN 'PLATFORM' ELSE 'BUYER' END
                WHERE m.shop_id IS NULL AND (m.conversation_key IS NULL OR m.conversation_key = '')
                  AND (ps.user_id IS NOT NULL OR pr.user_id IS NOT NULL)
                """);
        int dmRows = jdbc.update("""
                UPDATE chat_message
                SET conversation_key = CONCAT('DM:', LEAST(sender_id, receiver_id), ':', GREATEST(sender_id, receiver_id)),
                    sender_role = 'USER'
                WHERE conversation_key IS NULL OR conversation_key = ''
                """);
        jdbc.update("""
                INSERT IGNORE INTO chat_conversation_read(user_id, conversation_key, last_read_id)
                SELECT receiver_id, conversation_key, MAX(id) FROM chat_message
                WHERE read_flag = 1 AND conversation_key IS NOT NULL
                GROUP BY receiver_id, conversation_key
                """);
        if (shopRows + platformRows + dmRows > 0) {
            log.info("客服会话归属升级：店铺 {} 条、平台 {} 条、普通 {} 条", shopRows, platformRows, dmRows);
        }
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
}
