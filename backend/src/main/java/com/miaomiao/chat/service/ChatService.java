package com.miaomiao.chat.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.risk.service.RiskService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 阶段 7 二期：站内聊天消息（WebSocket 实时收发 + REST 历史/会话）。
 */
@Service
@RequiredArgsConstructor
public class ChatService {

    private final JdbcTemplate jdbcTemplate;
    private final RiskService riskService;

    public Map<String, Object> sendMessage(Long senderId, Long receiverId, Long shopId, String content, String msgType) {
        if (receiverId == null) throw new BusinessException("请选择聊天对象");
        if (senderId.equals(receiverId)) throw new BusinessException("不能给自己发送消息");
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) throw new BusinessException("消息内容不能为空");
        if (text.length() > 1000) throw new BusinessException("消息内容不能超过 1000 字");
        String type = msgType == null || msgType.isBlank() ? "TEXT" : msgType.trim().toUpperCase();
        if (!Set.of("TEXT", "IMAGE", "ORDER").contains(type)) type = "TEXT";
        Integer exists = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id = ?", Integer.class, receiverId);
        if (exists == null || exists == 0) throw new BusinessException(404, "聊天对象不存在");
        final String finalType = type;
        String hit = "TEXT".equals(type) ? riskService.sensitiveHit(text) : null;
        final boolean hidden = hit != null;
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO chat_message(sender_id, receiver_id, shop_id, content, msg_type, read_flag, hidden) VALUES(?, ?, ?, ?, ?, 0, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, senderId); ps.setLong(2, receiverId);
            if (shopId == null) ps.setNull(3, java.sql.Types.BIGINT); else ps.setLong(3, shopId);
            ps.setString(4, text); ps.setString(5, finalType);
            ps.setInt(6, hidden ? 1 : 0);
            return ps;
        }, kh);
        long id = kh.getKey().longValue();
        if (hidden) {
            riskService.recordException("CONTENT", "MEDIUM", "聊天消息命中敏感词已自动隐藏",
                    "消息 #" + id + " 命中「" + hit + "」，已自动隐藏，请抽查处理。",
                    "CHAT_MESSAGE", id, shopId);
        }
        return findMessage(id, senderId);
    }

    /** 命中敏感词的消息原内容留档给后台核查，前台统一显示占位文案，避免二次传播 */
    private void maskHidden(Map<String, Object> m) {
        Object hidden = m.get("hidden");
        boolean isHidden = hidden != null
                && (Boolean.TRUE.equals(hidden)
                    || (hidden instanceof Number n && n.intValue() == 1)
                    || "1".equals(String.valueOf(hidden)));
        boolean image = "IMAGE".equals(String.valueOf(m.get("msgType")));
        if (isHidden) {
            m.put("content", image ? "[图片]" : "该消息涉嫌违规，已隐藏");
            m.put("hidden", true);
        } else {
            if (image) m.put("content", "[图片]");
            m.put("hidden", false);
        }
    }

    private Map<String, Object> findMessage(long id, Long viewerId) {
        Map<String, Object> m = jdbcTemplate.queryForMap("""
                SELECT m.id, m.sender_id AS senderId, m.receiver_id AS receiverId, m.shop_id AS shopId,
                       m.content, m.msg_type AS msgType, m.read_flag AS readFlag, m.hidden, m.created_at AS createdAt,
                       COALESCE(su.nickname, su.username) AS senderName
                FROM chat_message m LEFT JOIN sys_user su ON su.id = m.sender_id WHERE m.id = ?
                """, id);
        m.put("isMine", viewerId != null && viewerId.equals(((Number) m.get("senderId")).longValue()));
        maskHidden(m);
        if (m.get("shopId") != null) {
            List<Map<String, Object>> shop = jdbcTemplate.queryForList("SELECT shop_name AS shopName FROM shop WHERE id = ?", m.get("shopId"));
            if (!shop.isEmpty()) m.put("shopName", shop.get(0).get("shopName"));
        }
        return m;
    }

    public List<Map<String, Object>> conversations(Long userId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT c.id, c.sender_id AS senderId, c.receiver_id AS receiverId, c.shop_id AS shopId,
                       c.content, c.msg_type AS msgType, c.read_flag AS readFlag, c.hidden, c.created_at AS createdAt,
                       CASE WHEN c.sender_id = ? THEN c.receiver_id ELSE c.sender_id END AS peerId
                FROM chat_message c
                JOIN (
                    SELECT CASE WHEN sender_id = ? THEN receiver_id ELSE sender_id END AS peer_id, MAX(id) AS max_id
                    FROM chat_message WHERE sender_id = ? OR receiver_id = ? GROUP BY peer_id
                ) t ON c.id = t.max_id
                ORDER BY c.id DESC
                """, userId, userId, userId, userId);
        for (Map<String, Object> m : rows) {
            Long peerId = ((Number) m.get("peerId")).longValue();
            maskHidden(m);
            m.put("peerName", displayName(peerId));
            m.put("isMine", userId.equals(((Number) m.get("senderId")).longValue()));
            Long unread = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM chat_message WHERE sender_id = ? AND receiver_id = ? AND read_flag = 0",
                    Long.class, peerId, userId);
            m.put("unreadCount", unread == null ? 0 : unread);
            if (m.get("shopId") != null) {
                List<Map<String, Object>> shop = jdbcTemplate.queryForList("SELECT shop_name AS shopName FROM shop WHERE id = ?", m.get("shopId"));
                if (!shop.isEmpty()) m.put("shopName", shop.get(0).get("shopName"));
            }
        }
        return rows;
    }

    @Transactional
    public Map<String, Object> history(Long userId, Long peerId, int page, int size) {
        if (peerId == null) throw new BusinessException("缺少聊天对象参数");
        if (userId.equals(peerId)) throw new BusinessException("不能与自己聊天");
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        markRead(userId, peerId);
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_message WHERE (sender_id = ? AND receiver_id = ?) OR (sender_id = ? AND receiver_id = ?)",
                Long.class, userId, peerId, peerId, userId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT m.id, m.sender_id AS senderId, m.receiver_id AS receiverId, m.shop_id AS shopId,
                       m.content, m.msg_type AS msgType, m.read_flag AS readFlag, m.hidden, m.created_at AS createdAt,
                       COALESCE(su.nickname, su.username) AS senderName
                FROM chat_message m LEFT JOIN sys_user su ON su.id = m.sender_id
                WHERE (m.sender_id = ? AND m.receiver_id = ?) OR (m.sender_id = ? AND m.receiver_id = ?)
                ORDER BY m.id DESC LIMIT ?, ?
                """, userId, peerId, peerId, userId, (p - 1) * s, s);
        Collections.reverse(rows);
        for (Map<String, Object> m : rows) {
            m.put("isMine", userId.equals(((Number) m.get("senderId")).longValue()));
            maskHidden(m);
            m.put("senderName", displayName(((Number) m.get("senderId")).longValue()));
            if (m.get("shopId") != null) {
                List<Map<String, Object>> shop = jdbcTemplate.queryForList("SELECT shop_name AS shopName FROM shop WHERE id = ?", m.get("shopId"));
                if (!shop.isEmpty()) m.put("shopName", shop.get(0).get("shopName"));
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("list", rows);
        res.put("total", total == null ? 0 : total);
        res.put("page", p);
        res.put("size", s);
        res.put("peer", peerInfo(peerId));
        return res;
    }

    public Map<String, Object> peerInfo(Long peerId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, username, nickname, COALESCE(nickname, username) AS displayName FROM sys_user WHERE id = ?", peerId);
        if (rows.isEmpty()) throw new BusinessException(404, "聊天对象不存在");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("peerName", displayName(peerId));
        m.put("nickname", m.get("peerName"));
        return m;
    }

    /** 聊天窗口只展示安全昵称：平台工作人员统一显示为平台客服，绝不回传内部 ID/账号 */
    private String displayName(Long userId) {
        if (userId == null) return "对方";
        Long platform = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                WHERE ur.user_id = ? AND r.scope = 'PLATFORM'
                """, Long.class, userId);
        if (platform != null && platform > 0) return "平台客服";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT nickname, username FROM sys_user WHERE id = ?", userId);
        if (rows.isEmpty()) return "对方";
        Object nick = rows.get(0).get("nickname");
        if (nick != null && !String.valueOf(nick).isBlank()) return String.valueOf(nick);
        return "对方";
    }

    public int markRead(Long userId, Long peerId) {
        if (peerId == null) throw new BusinessException("缺少聊天对象参数");
        return jdbcTemplate.update(
                "UPDATE chat_message SET read_flag = 1, read_at = NOW() WHERE sender_id = ? AND receiver_id = ? AND read_flag = 0",
                peerId, userId);
    }

    public long unreadTotal(Long userId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_message WHERE receiver_id = ? AND read_flag = 0", Long.class, userId);
        return n == null ? 0 : n;
    }

    public List<Map<String, Object>> contacts(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT u.id AS userId, COALESCE(u.nickname, u.username) AS nickname, u.username
                FROM sys_user u WHERE u.id <> ? AND u.status = 'ACTIVE' ORDER BY u.id DESC LIMIT 50
                """, userId);
    }

    /** 获取店铺客服账号（商家负责人；平台自营回退到平台管理员） */
    public Map<String, Object> shopContact(Long shopId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT s.id AS shopId, s.shop_name AS shopName,
                       COALESCE(m.user_id,
                                (SELECT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                                 WHERE r.code = 'ADMIN' ORDER BY ur.user_id LIMIT 1)) AS userId
                FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                """, shopId);
        if (rows.isEmpty()) throw new BusinessException(404, "店铺不存在");
        Map<String, Object> row = rows.get(0);
        if (row.get("userId") == null) throw new BusinessException("该店铺暂未配置客服账号");
        long uid = ((Number) row.get("userId")).longValue();
        Map<String, Object> peer = peerInfo(uid);
        row.put("nickname", peer.get("peerName"));
        return row;
    }
}