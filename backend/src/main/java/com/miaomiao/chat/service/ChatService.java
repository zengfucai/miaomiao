package com.miaomiao.chat.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.ForbiddenException;
import com.miaomiao.chat.ws.ChatWebSocketHandler;
import com.miaomiao.risk.service.RiskService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 站内客服会话：会话绑定店铺而非店主个人账号。
 * - SHOP:{shopId}:{buyerId}：店主与有客服权限的店员共享同一批会话；
 * - PLATFORM:{buyerId}：买家与平台客服，与店铺会话隔离；
 * - DM:{小id}:{大id}：历史点对点会话兼容。
 */
@Service
@RequiredArgsConstructor
public class ChatService {

    private final JdbcTemplate jdbcTemplate;
    private final RiskService riskService;
    private final ObjectMapper objectMapper;

    private static final Set<String> MESSAGE_TYPES = Set.of("TEXT", "IMAGE", "PRODUCT", "ORDER");
    private static final int RATE_LIMIT_COUNT = 5;
    private static final long RATE_LIMIT_WINDOW_MS = 10_000L;
    private static final String PLATFORM_AUTO_REPLY =
            "您好，这里是喵喵购物平台客服。人工客服在线时间为每天 9:00-21:00，非值守时段留言会在 24 小时内回复；涉及退款、账号安全请一并提供订单号。";

    private final Map<Long, Deque<Long>> sendWindow = new ConcurrentHashMap<>();
    private final Map<Long, Long> platformAutoReplyAt = new ConcurrentHashMap<>();

    // 站外交易识别：手机号打码、微信号/QQ打码、外链断开、转账引导提示
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
    private static final Pattern WECHAT = Pattern.compile("(微信|weixin|wechat|wx|vx|v信|威信)\\s*[:：]?\\s*([A-Za-z][A-Za-z0-9_-]{4,19})", Pattern.CASE_INSENSITIVE);
    private static final Pattern QQ = Pattern.compile("(qq|扣扣)\\s*[:：]?\\s*([1-9]\\d{4,11})", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL = Pattern.compile("(https?://\\S+|www\\.\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFFSITE = Pattern.compile("私下转账|先转账|转账给我|扫码付款|加我微信|加微信|微信支付|支付宝转账|脱离平台|站外交易", Pattern.CASE_INSENSITIVE);

    public Map<String, Object> sendMessage(Long senderId, Long receiverId, Long shopId,
                                           String content, String msgType) {
        return sendMessage(senderId, receiverId, shopId, content, msgType, null, null, null, null);
    }

    @Transactional
    public Map<String, Object> sendMessage(Long senderId, Long receiverId, Long shopId,
                                           String content, String msgType,
                                           Long contextId, String contextType, String requestedKey) {
        return sendMessage(senderId, receiverId, shopId, content, msgType, contextId, contextType, requestedKey, null);
    }

    @Transactional
    public Map<String, Object> sendMessage(Long senderId, Long receiverId, Long shopId,
                                           String content, String msgType,
                                           Long contextId, String contextType, String requestedKey, Long contextSubId) {
        if (senderId == null) throw new ForbiddenException("请先登录");
        rateLimit(senderId);
        String type = normalizeType(msgType, contextType);
        String text = content == null ? "" : content.trim();
        Long ctxId = contextId;
        String ctxType = contextType == null ? null : contextType.trim().toUpperCase();
        if ("PRODUCT".equals(type) || "ORDER".equals(type)) {
            ctxType = type;
            if (ctxId == null) throw new BusinessException("缺少商品/订单信息");
        }
        if ("TEXT".equals(type) && text.isEmpty()) throw new BusinessException("消息内容不能为空");
        if ("IMAGE".equals(type) && text.isEmpty()) throw new BusinessException("图片地址不能为空");
        if (text.length() > 1000) throw new BusinessException("消息内容不能超过 1000 字");

        String role;
        String key;
        Long targetUserId;
        Long buyerId;
        Map<String, Object> shop = null;
        if (shopId != null) {
            shop = loadShop(shopId);
            boolean member = isShopMember(senderId, shopId);
            if (!member && isAnyShopStaff(senderId, shopId)) {
                throw new ForbiddenException("当前店铺角色无客服接待权限");
            }
            buyerId = member ? receiverId : senderId;
            if (buyerId == null) throw new BusinessException("请选择要接待的买家");
            if (buyerId.equals(senderId) && member) throw new BusinessException("不能给自己发送消息");
            key = shopKey(shopId, buyerId);
            role = member ? "SHOP" : "BUYER";
            targetUserId = member ? buyerId : shopOwnerId(shopId);
        } else if (requestedKey != null && requestedKey.startsWith("PLATFORM:")) {
            buyerId = parseTailId(requestedKey);
            if (buyerId == null) throw new BusinessException("平台会话参数不正确");
            boolean platform = isPlatformUser(senderId);
            if (!platform && !senderId.equals(buyerId)) throw new ForbiddenException("无权发送该会话");
            key = "PLATFORM:" + buyerId;
            role = platform ? "PLATFORM" : "BUYER";
            targetUserId = platform ? buyerId : (receiverId != null ? receiverId : platformAgentId());
        } else if (receiverId != null && isPlatformUser(receiverId) && !isPlatformUser(senderId)) {
            key = "PLATFORM:" + senderId;
            buyerId = senderId;
            role = "BUYER";
            targetUserId = receiverId;
        } else {
            if (receiverId == null) throw new BusinessException("请选择聊天对象");
            if (senderId.equals(receiverId)) throw new BusinessException("不能给自己发送消息");
            buyerId = null;
            key = dmKey(senderId, receiverId);
            role = isPlatformUser(senderId) ? "PLATFORM" : "USER";
            targetUserId = receiverId;
        }
        Integer exists = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_user WHERE id = ?", Integer.class, targetUserId);
        if (exists == null || exists == 0) throw new BusinessException(404, "聊天对象不存在");

        if ("PRODUCT".equals(type) || "ORDER".equals(type)) {
            Map<String, Object> snapshot = buildContext(type, ctxId, shopId, senderId, contextSubId);
            if (snapshot == null) throw new BusinessException(404, "商品或订单不存在");
            if (text.isEmpty()) text = ("PRODUCT".equals(type) ? "商品咨询：" : "订单咨询：") + snapshot.getOrDefault("name", snapshot.getOrDefault("orderNo", ""));
            Map<String, Object> saved = insertMessage(senderId, targetUserId, shopId, text, type, key, role,
                    ctxType, ctxId, snapshot, null);
            if ("BUYER".equals(role) && key.startsWith("SHOP:") && isPlatformUser(senderId)) {
                // 平台自营店铺由平台人员接待，无需自动回复
            }
            return saved;
        }

        RiskScan risk = scanOffsite(text, "TEXT".equals(type));
        String stored = risk.content;
        if ("IMAGE".equals(type)) stored = text;
        Map<String, Object> saved = insertMessage(senderId, targetUserId, shopId, stored, type, key, role,
                null, null, null, risk.warning);
        if (risk.warning != null) {
            riskService.notifyUser(senderId, "聊天安全提醒", risk.warning + " 请勿脱离平台交易，谨防资金损失。", "CHAT", ((Number) saved.get("id")).longValue());
            riskService.notifyUser(targetUserId, "聊天安全提醒", risk.warning + " 请勿脱离平台交易，谨防资金损失。", "CHAT", ((Number) saved.get("id")).longValue());
        }
        if (key.startsWith("PLATFORM:") && "BUYER".equals(role)) {
            ensurePlatformAutoReply(senderId, targetUserId);
        }
        return saved;
    }

    private Map<String, Object> insertMessage(Long senderId, Long receiverId, Long shopId, String text, String type,
                                              String key, String role, String contextType, Long contextId,
                                              Map<String, Object> context, String riskWarning) {
        String hit = "TEXT".equals(type) ? riskService.sensitiveHit(text) : null;
        boolean hidden = hit != null;
        String ctxJson = null;
        if (context != null) {
            try { ctxJson = objectMapper.writeValueAsString(context); } catch (Exception ignored) { }
        }
        final String finalCtxJson = ctxJson;
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement("""
                    INSERT INTO chat_message(sender_id, receiver_id, shop_id, content, msg_type, read_flag, hidden,
                                             conversation_key, context_type, context_id, context_json, sender_role, risk_warning)
                    VALUES(?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, senderId);
            ps.setLong(2, receiverId);
            if (shopId == null) ps.setNull(3, java.sql.Types.BIGINT); else ps.setLong(3, shopId);
            ps.setString(4, text);
            ps.setString(5, type);
            ps.setInt(6, hidden ? 1 : 0);
            ps.setString(7, key);
            if (contextType == null) ps.setNull(8, java.sql.Types.VARCHAR); else ps.setString(8, contextType);
            if (contextId == null) ps.setNull(9, java.sql.Types.BIGINT); else ps.setLong(9, contextId);
            if (finalCtxJson == null) ps.setNull(10, java.sql.Types.LONGVARCHAR); else ps.setString(10, finalCtxJson);
            ps.setString(11, role);
            if (riskWarning == null) ps.setNull(12, java.sql.Types.VARCHAR); else ps.setString(12, riskWarning);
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

    private String normalizeType(String msgType, String contextType) {
        String type = msgType == null || msgType.isBlank() ? "TEXT" : msgType.trim().toUpperCase();
        if (contextType != null && !contextType.isBlank()) {
            String c = contextType.trim().toUpperCase();
            if ("PRODUCT".equals(c) || "ORDER".equals(c)) type = c;
        }
        return MESSAGE_TYPES.contains(type) ? type : "TEXT";
    }

    /** 从商品页/订单页进入会话时，自动补一张不重复的上下文卡片 */
    @Transactional
    public Map<String, Object> ensureContext(Long userId, Long shopId, Long contextId, String contextType) {
        return ensureContext(userId, shopId, contextId, contextType, null);
    }

    @Transactional
    public Map<String, Object> ensureContext(Long userId, Long shopId, Long contextId, String contextType, Long subOrderId) {
        if (shopId == null || contextId == null) throw new BusinessException("缺少商品或订单参数");
        String type = contextType == null ? "" : contextType.trim().toUpperCase();
        if (!"PRODUCT".equals(type) && !"ORDER".equals(type)) throw new BusinessException("不支持的卡片类型");
        boolean member = isShopMember(userId, shopId);
        Long buyerId = member ? null : userId;
        if (member) {
            // 店员在接待会话中补卡片时必须明确买家，避免把卡片塞进错误会话
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT conversation_key AS conversationKey FROM chat_message
                    WHERE shop_id = ? AND context_type = ? AND context_id = ?
                    ORDER BY id DESC LIMIT 1
                    """, shopId, type, contextId);
            if (!rows.isEmpty()) return null;
            return null;
        }
        String key = shopKey(shopId, buyerId);
        Long exists = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM chat_message WHERE conversation_key = ? AND context_type = ? AND context_id = ?
                """, Long.class, key, type, contextId);
        if (exists != null && exists > 0) return null;
        Map<String, Object> saved = sendMessage(userId, null, shopId, "", type, contextId, type, key, subOrderId);
        return saved;
    }

    private Map<String, Object> findMessage(long id, Long viewerId) {
        Map<String, Object> m = jdbcTemplate.queryForMap("""
                SELECT m.id, m.sender_id AS senderId, m.receiver_id AS receiverId, m.shop_id AS shopId,
                       m.content, m.msg_type AS msgType, m.read_flag AS readFlag, m.hidden, m.created_at AS createdAt,
                       m.conversation_key AS conversationKey, m.context_type AS contextType, m.context_id AS contextId,
                       m.context_json AS contextJson, m.sender_role AS senderRole, m.risk_warning AS riskWarning,
                       COALESCE(su.nickname, su.username) AS senderName
                FROM chat_message m LEFT JOIN sys_user su ON su.id = m.sender_id WHERE m.id = ?
                """, id);
        return enrichMessage(m, viewerId);
    }

    private Map<String, Object> enrichMessage(Map<String, Object> m, Long viewerId) {
        m.put("isMine", viewerId != null && m.get("senderId") != null
                && viewerId.equals(((Number) m.get("senderId")).longValue()));
        maskHidden(m);
        Long senderId = m.get("senderId") == null ? null : ((Number) m.get("senderId")).longValue();
        if (senderId != null) m.put("senderName", displayName(senderId));
        String key = (String) m.get("conversationKey");
        if (m.get("shopId") != null) {
            List<Map<String, Object>> shop = jdbcTemplate.queryForList(
                    "SELECT shop_name AS shopName FROM shop WHERE id = ?", m.get("shopId"));
            if (!shop.isEmpty()) m.put("shopName", shop.get(0).get("shopName"));
        }
        String ctxJson = (String) m.remove("contextJson");
        if (ctxJson != null && !ctxJson.isBlank()) {
            try { m.put("context", objectMapper.readValue(ctxJson, new TypeReference<Map<String, Object>>() { })); }
            catch (Exception ignored) { }
        }
        if (m.get("senderRole") == null && key != null) {
            String role = "USER";
            if (senderId != null && isPlatformUser(senderId)) {
                role = "PLATFORM";
            } else if (key.startsWith("SHOP:")) {
                Long sid = m.get("shopId") == null ? parseShopId(key) : ((Number) m.get("shopId")).longValue();
                role = sid != null && isShopMember(senderId, sid) ? "SHOP" : "BUYER";
            } else if (key.startsWith("PLATFORM:")) {
                role = "BUYER";
            }
            m.put("senderRole", role);
        }
        m.put("conversationKey", key);
        // 买家只看到店铺身份，不展示具体接待店员的昵称；商家侧仍看到买家昵称
        if ("SHOP".equals(String.valueOf(m.get("senderRole"))) && viewerId != null
                && m.get("shopName") != null && key != null && key.startsWith("SHOP:")) {
            String[] parts = key.split(":");
            if (parts.length >= 3 && String.valueOf(viewerId).equals(parts[2])) {
                m.put("senderName", m.get("shopName"));
            }
        }
        return m;
    }

    /** 命中敏感词的消息原内容留档给后台核查，前台统一显示占位文案，避免二次传播 */
    private void maskHidden(Map<String, Object> m) {
        Object hidden = m.get("hidden");
        boolean isHidden = hidden != null
                && (Boolean.TRUE.equals(hidden)
                || (hidden instanceof Number n && n.intValue() == 1)
                || "1".equals(String.valueOf(hidden)));
        boolean image = "IMAGE".equals(String.valueOf(m.get("msgType")));
        String type = String.valueOf(m.get("msgType"));
        if (isHidden) {
            m.put("content", image ? "[图片]" : ("PRODUCT".equals(type) || "ORDER".equals(type) ? "该咨询卡片涉嫌违规，已隐藏" : "该消息涉嫌违规，已隐藏"));
            m.put("hidden", true);
        } else {
            // 图片消息必须保留真实地址供灯箱预览；隐藏态才替换为占位文案
            m.put("hidden", false);
        }
    }

    public List<Map<String, Object>> conversations(Long userId) {
        List<String> keys = conversationKeys(userId);
        if (keys.isEmpty()) return new ArrayList<>();
        Map<String, Object> latest = new LinkedHashMap<>();
        int batch = 500;
        for (int i = 0; i < keys.size(); i += batch) {
            List<String> part = keys.subList(i, Math.min(keys.size(), i + batch));
            String marks = String.join(",", Collections.nCopies(part.size(), "?"));
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT c.id, c.sender_id AS senderId, c.receiver_id AS receiverId, c.shop_id AS shopId,
                           c.content, c.msg_type AS msgType, c.read_flag AS readFlag, c.hidden, c.created_at AS createdAt,
                           c.conversation_key AS conversationKey, c.context_type AS contextType, c.context_id AS contextId,
                           c.context_json AS contextJson, c.sender_role AS senderRole, c.risk_warning AS riskWarning
                    FROM chat_message c
                    JOIN (SELECT conversation_key, MAX(id) AS max_id FROM chat_message
                          WHERE conversation_key IN (%s) GROUP BY conversation_key) t ON c.id = t.max_id
                    ORDER BY c.id DESC
                    """.formatted(marks), part.toArray());
            for (Map<String, Object> row : rows) latest.put(String.valueOf(row.get("conversationKey")), row);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (String key : keys) {
            Map<String, Object> row = (Map<String, Object>) latest.get(key);
            if (row == null) continue;
            Map<String, Object> m = enrichMessage(new LinkedHashMap<>(row), userId);
            enrichConversation(m, userId, key);
            result.add(m);
        }
        result.sort((a, b) -> Long.compare(((Number) b.get("id")).longValue(), ((Number) a.get("id")).longValue()));
        return result;
    }

    private List<String> conversationKeys(Long userId) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        List<Long> shopIds = shopIdsForUser(userId);
        if (!shopIds.isEmpty()) {
            String marks = String.join(",", Collections.nCopies(shopIds.size(), "?"));
            keys.addAll(jdbcTemplate.queryForList("""
                    SELECT conversation_key FROM chat_message
                    WHERE shop_id IN (%s) AND conversation_key LIKE 'SHOP:%%'
                    GROUP BY conversation_key ORDER BY MAX(id) DESC
                    """.formatted(marks), String.class, shopIds.toArray()));
        }
        if (isPlatformUser(userId)) {
            keys.addAll(jdbcTemplate.queryForList("""
                    SELECT conversation_key FROM chat_message
                    WHERE conversation_key LIKE 'PLATFORM:%' GROUP BY conversation_key ORDER BY MAX(id) DESC
                    """, String.class));
        } else {
            List<String> ids = jdbcTemplate.queryForList("""
                    SELECT conversation_key FROM chat_message
                    WHERE conversation_key LIKE CONCAT('SHOP:%:', ?) OR conversation_key = CONCAT('PLATFORM:', ?)
                    GROUP BY conversation_key ORDER BY MAX(id) DESC
                    """, String.class, userId, userId);
            keys.addAll(ids);
        }
        keys.addAll(jdbcTemplate.queryForList("""
                SELECT conversation_key FROM chat_message
                WHERE SUBSTRING_INDEX(conversation_key, ':', 2) = CONCAT('DM:', ?)
                   OR conversation_key LIKE CONCAT('DM:%:', ?)
                GROUP BY conversation_key ORDER BY MAX(id) DESC
                """, String.class, userId, userId));
        return new ArrayList<>(keys);
    }

    private void enrichConversation(Map<String, Object> m, Long viewerId, String key) {
        String kind = key.startsWith("SHOP:") ? "SHOP" : key.startsWith("PLATFORM:") ? "PLATFORM" : "DM";
        Long buyerId = null;
        Long shopId = m.get("shopId") == null ? null : ((Number) m.get("shopId")).longValue();
        String shopName = (String) m.get("shopName");
        if ("SHOP".equals(kind)) {
            buyerId = parseTailId(key);
            boolean member = shopId != null && isShopMember(viewerId, shopId);
            m.put("title", member ? displayName(buyerId) : (shopName == null ? "店铺客服" : shopName));
            m.put("peerId", member ? buyerId : (shopId == null ? null : shopOwnerId(shopId)));
            m.put("isShopSide", member);
            m.put("buyerId", buyerId);
        } else if ("PLATFORM".equals(kind)) {
            buyerId = parseTailId(key);
            boolean platform = isPlatformUser(viewerId);
            m.put("title", platform ? displayName(buyerId) : "平台客服");
            m.put("peerId", platform ? buyerId : platformAgentId());
            m.put("isShopSide", platform);
            m.put("buyerId", buyerId);
        } else {
            Long peerId = m.get("senderId") != null && viewerId.equals(((Number) m.get("senderId")).longValue())
                    ? (m.get("receiverId") == null ? null : ((Number) m.get("receiverId")).longValue())
                    : (m.get("senderId") == null ? null : ((Number) m.get("senderId")).longValue());
            m.put("title", displayName(peerId));
            m.put("peerId", peerId);
            m.put("isShopSide", false);
        }
        m.put("kind", kind);
        m.put("shopId", shopId);
        if (shopName != null) m.put("shopName", shopName);
        m.put("canReply", Boolean.TRUE.equals(m.get("isShopSide")) || isPlatformUser(viewerId) || "DM".equals(kind));
        m.put("unreadCount", unreadFor(userIdOrZero(viewerId), key));
        m.put("peerOnline", peerOnline(viewerId, key));
        m.put("contextLabel", contextLabel(m));
    }

    private String contextLabel(Map<String, Object> m) {
        String type = String.valueOf(m.get("msgType"));
        if ("PRODUCT".equals(type)) return "[商品卡片]";
        if ("ORDER".equals(type)) return "[订单卡片]";
        if ("IMAGE".equals(type)) return "[图片]";
        return null;
    }

    private long unreadFor(Long userId, String key) {
        // 未读口径：客服侧（店主/店员/平台客服）只统计买家发来的消息，买家侧只统计客服发来的消息。
        // 店铺/平台客服是共享接待队列：任一客服打开会话即整店/整平台清零，三端数字保持一致。
        String senderFilter = "m.sender_id <> ?";
        Long senderArg = userId;
        boolean sharedSide = false;
        if (key != null && key.startsWith("SHOP:")) {
            Long shopId = parseShopId(key);
            Long buyerId = parseTailId(key);
            if (shopId != null && buyerId != null && isShopMember(userId, shopId)) {
                senderFilter = "m.sender_id = ?";
                senderArg = buyerId;
                sharedSide = true;
            }
        } else if (key != null && key.startsWith("PLATFORM:")) {
            Long buyerId = parseTailId(key);
            if (buyerId != null && isPlatformUser(userId)) {
                senderFilter = "m.sender_id = ?";
                senderArg = buyerId;
                sharedSide = true;
            }
        }
        Long n;
        if (sharedSide) {
            n = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM chat_message m WHERE m.conversation_key = ? AND m.sender_id = ? AND m.read_flag = 0",
                    Long.class, key, senderArg);
        } else {
            String unreadSql = "SELECT COUNT(*) FROM chat_message m "
                    + "LEFT JOIN chat_conversation_read r ON r.user_id = ? AND r.conversation_key = m.conversation_key "
                    + "WHERE m.conversation_key = ? AND " + senderFilter
                    + " AND m.id > COALESCE(r.last_read_id, 0)";
            n = jdbcTemplate.queryForObject(unreadSql, Long.class, userId, key, senderArg);
        }
        return n == null ? 0 : n;
    }

    public Map<String, Object> history(Long userId, Long peerId, int page, int size) {
        return history(userId, peerId, null, null, page, size);
    }

    public Map<String, Object> history(Long userId, Long peerId, String conversationKey, Long shopId, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        String key = resolveKey(userId, peerId, conversationKey, shopId);
        markRead(userId, key);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT m.id, m.sender_id AS senderId, m.receiver_id AS receiverId, m.shop_id AS shopId,
                       m.content, m.msg_type AS msgType, m.read_flag AS readFlag, m.hidden, m.created_at AS createdAt,
                       m.conversation_key AS conversationKey, m.context_type AS contextType, m.context_id AS contextId,
                       m.context_json AS contextJson, m.sender_role AS senderRole, m.risk_warning AS riskWarning
                FROM chat_message m WHERE m.conversation_key = ?
                ORDER BY m.id DESC LIMIT ?, ?
                """, key, (p - 1) * s, s);
        Collections.reverse(rows);
        for (Map<String, Object> m : rows) enrichMessage(m, userId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("list", rows);
        res.put("total", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_message WHERE conversation_key = ?", Long.class, key));
        res.put("page", p);
        res.put("size", s);
        res.put("conversationKey", key);
        res.put("peer", conversationPeer(userId, key, peerId));
        res.put("peerOnline", peerOnline(userId, key));
        return res;
    }

    private String resolveKey(Long userId, Long peerId, String conversationKey, Long shopId) {
        if (conversationKey != null && !conversationKey.isBlank()) {
            String key = conversationKey.trim();
            if (key.startsWith("SHOP:")) {
                Long sid = parseShopId(key);
                if (sid == null || (!isShopMember(userId, sid) && !key.endsWith(":" + userId))) {
                    throw new ForbiddenException("无权查看该店铺会话");
                }
                if (isAnyShopStaff(userId, sid) && !isShopMember(userId, sid)) {
                    throw new ForbiddenException("当前店铺角色无客服接待权限");
                }
                return key;
            }
            if (key.startsWith("PLATFORM:")) {
                Long buyerId = parseTailId(key);
                if (!isPlatformUser(userId) && !userId.equals(buyerId)) throw new ForbiddenException("无权查看该会话");
                return key;
            }
            if (key.startsWith("DM:")) {
                String[] parts = key.split(":");
                boolean participant = parts.length >= 3
                        && (String.valueOf(userId).equals(parts[1]) || String.valueOf(userId).equals(parts[2]));
                if (!participant) throw new ForbiddenException("无权查看该会话");
                return key;
            }
            return key;
        }
        if (shopId != null) {
            boolean member = isShopMember(userId, shopId);
            if (!member && isAnyShopStaff(userId, shopId)) throw new ForbiddenException("当前店铺角色无客服接待权限");
            Long buyerId = member ? peerId : userId;
            if (buyerId == null) throw new BusinessException("请选择要接待的买家");
            return shopKey(shopId, buyerId);
        }
        if (peerId != null && isPlatformUser(peerId)) return "PLATFORM:" + userId;
        if (peerId == null) throw new BusinessException("缺少聊天对象参数");
        return dmKey(userId, peerId);
    }

    private boolean peerOnline(Long viewerId, String key) {
        if (key == null) return false;
        if (key.startsWith("SHOP:")) {
            Long shopId = parseShopId(key);
            Long buyerId = parseTailId(key);
            if (shopId == null || buyerId == null) return false;
            if (isShopMember(viewerId, shopId)) return ChatWebSocketHandler.isUserOnline(buyerId);
            return shopOnline(shopId);
        }
        if (key.startsWith("PLATFORM:")) {
            Long buyerId = parseTailId(key);
            if (buyerId == null) return false;
            if (isPlatformUser(viewerId)) return ChatWebSocketHandler.isUserOnline(buyerId);
            return anyPlatformOnline();
        }
        Long peerId = parseTailId(key);
        if (peerId == null) return false;
        return ChatWebSocketHandler.isUserOnline(peerId);
    }

    private boolean shopOnline(Long shopId) {
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT m.user_id FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                UNION
                SELECT ss.user_id FROM shop_staff ss
                JOIN sys_role_permission rp
                  ON rp.role_id = ss.role_id
                  OR FIND_IN_SET(rp.role_id, REPLACE(REPLACE(COALESCE(ss.extra_role_ids, ''), '[', ''), ']', '')) > 0
                JOIN sys_permission p ON p.id = rp.permission_id AND p.code = 'shop:service:manage'
                WHERE ss.shop_id = ? AND ss.status = 'ACTIVE'
                """, Long.class, shopId, shopId);
        for (Long id : ids) if (ChatWebSocketHandler.isUserOnline(id)) return true;
        return false;
    }

    private boolean anyPlatformOnline() {
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT DISTINCT u.id FROM sys_user u
                JOIN sys_user_role ur ON ur.user_id = u.id
                JOIN sys_role r ON r.id = ur.role_id
                JOIN sys_role_permission rp ON rp.role_id = r.id
                JOIN sys_permission p ON p.id = rp.permission_id
                WHERE r.scope = 'PLATFORM' AND u.status = 'NORMAL'
                  AND p.code IN ('admin:chat:manage', 'admin:aftersale:manage')
                """, Long.class);
        for (Long id : ids) if (ChatWebSocketHandler.isUserOnline(id)) return true;
        return false;
    }

    private Map<String, Object> conversationPeer(Long viewerId, String key, Long fallbackPeerId) {
        Map<String, Object> peer = new LinkedHashMap<>();
        peer.put("conversationKey", key);
        if (key.startsWith("SHOP:")) {
            Long shopId = parseShopId(key);
            Long buyerId = parseTailId(key);
            boolean member = shopId != null && isShopMember(viewerId, shopId);
            Map<String, Object> shop = shopId == null ? null : loadShop(shopId);
            peer.put("kind", "SHOP");
            peer.put("shopId", shopId);
            peer.put("shopName", shop == null ? null : shop.get("shopName"));
            peer.put("buyerId", buyerId);
            peer.put("peerId", member ? buyerId : shopOwnerId(shopId));
            peer.put("peerName", member ? displayName(buyerId) : "店铺客服");
            peer.put("isShopSide", member);
            peer.put("canReply", member);
        } else if (key.startsWith("PLATFORM:")) {
            Long buyerId = parseTailId(key);
            boolean platform = isPlatformUser(viewerId);
            peer.put("kind", "PLATFORM");
            peer.put("buyerId", buyerId);
            peer.put("peerId", platform ? buyerId : platformAgentId());
            peer.put("peerName", platform ? displayName(buyerId) : "平台客服");
            peer.put("isShopSide", platform);
            peer.put("canReply", platform);
        } else {
            peer.put("kind", "DM");
            peer.put("peerId", fallbackPeerId);
            peer.put("peerName", fallbackPeerId == null ? "对方" : displayName(fallbackPeerId));
            peer.put("canReply", true);
        }
        return peer;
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
        if (isPlatformUser(userId)) return "平台客服";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT nickname FROM sys_user WHERE id = ?", userId);
        if (rows.isEmpty()) return "对方";
        Object nick = rows.get(0).get("nickname");
        if (nick != null && !String.valueOf(nick).isBlank()) return String.valueOf(nick);
        return "用户" + userId;
    }

    public int markRead(Long userId, Long peerId) {
        if (peerId == null) throw new BusinessException("缺少聊天对象参数");
        return markRead(userId, dmKey(userId, peerId));
    }

    public int markRead(Long userId, String conversationKey) {
        if (conversationKey == null || conversationKey.isBlank()) throw new BusinessException("缺少会话参数");
        beforeRead(userId, conversationKey);
        Long max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id),0) FROM chat_message WHERE conversation_key = ?", Long.class, conversationKey);
        if (max == null || max == 0) return 0;
        jdbcTemplate.update("""
                INSERT INTO chat_conversation_read(user_id, conversation_key, last_read_id) VALUES(?, ?, ?)
                ON DUPLICATE KEY UPDATE last_read_id = GREATEST(last_read_id, VALUES(last_read_id)), updated_at = NOW()
                """, userId, conversationKey, max);
        Long buyerId = null;
        boolean sharedSide = false;
        if (conversationKey.startsWith("SHOP:")) {
            Long shopId = parseShopId(conversationKey);
            Long tail = parseTailId(conversationKey);
            if (shopId != null && tail != null && isShopMember(userId, shopId)) {
                buyerId = tail;
                sharedSide = true;
            }
        } else if (conversationKey.startsWith("PLATFORM:") && isPlatformUser(userId)) {
            buyerId = parseTailId(conversationKey);
            sharedSide = buyerId != null;
        }
        if (sharedSide) {
            // 店铺/平台客服共享接待：任一客服打开即把该会话买家消息整体置已读，避免商家/店员角标不一致。
            jdbcTemplate.update("""
                    UPDATE chat_message SET read_flag = 1, read_at = NOW()
                    WHERE conversation_key = ? AND sender_id = ? AND read_flag = 0
                    """, conversationKey, buyerId);
        } else {
            jdbcTemplate.update("""
                    UPDATE chat_message SET read_flag = 1, read_at = NOW()
                    WHERE conversation_key = ? AND receiver_id = ? AND read_flag = 0
                    """, conversationKey, userId);
        }
        return max.intValue();
    }

    private void beforeRead(Long userId, String key) {
        // 仅用于前端角标同步，保留方法占位，避免批量读时额外查询
    }

    public long unreadTotal(Long userId) {
        long total = 0;
        for (Map<String, Object> c : conversations(userId)) {
            Object n = c.get("unreadCount");
            if (n instanceof Number num) total += num.longValue();
        }
        return total;
    }

    public List<Map<String, Object>> contacts(Long userId) {
        List<Long> shopIds = shopIdsForUser(userId);
        if (!shopIds.isEmpty()) {
            String marks = String.join(",", Collections.nCopies(shopIds.size(), "?"));
            List<Object> args = new ArrayList<>(shopIds);
            return jdbcTemplate.queryForList("""
                    SELECT u.id AS userId, COALESCE(u.nickname, CONCAT('用户', u.id)) AS nickname, u.username
                    FROM sys_user u
                    WHERE u.id IN (SELECT DISTINCT o.user_id FROM order_main o
                                   JOIN order_sub os ON os.order_id = o.id
                                   WHERE os.shop_id IN (%s))
                    ORDER BY u.id DESC LIMIT 50
                    """.formatted(marks), args.toArray());
        }
        Long platform = platformAgentId();
        if (platform == null) return new ArrayList<>();
        return jdbcTemplate.queryForList("""
                SELECT id AS userId, '平台客服' AS nickname, NULL AS username FROM sys_user WHERE id = ?
                """, platform);
    }

    /** 获取店铺客服账号（店主；平台自营回退到平台管理员），店员通过店铺会话共享接待 */
    public Map<String, Object> shopContact(Long shopId) {
        Map<String, Object> shop = loadShop(shopId);
        Long ownerId = shopOwnerId(shopId);
        if (ownerId == null) ownerId = platformAgentId();
        if (ownerId == null) throw new BusinessException("该店铺暂未配置客服账号");
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("shopId", shopId);
        row.put("shopName", shop.get("shopName"));
        row.put("userId", ownerId);
        row.put("nickname", isPlatformUser(ownerId) ? "平台客服" : displayName(ownerId));
        row.put("agentUserIds", shopAgentIds(shopId));
        return row;
    }

    /** 平台客服入口：买家与平台的独立会话，首次进入自动说明人工时效 */
    @Transactional
    public Map<String, Object> platformContact(Long userId) {
        Long agentId = platformAgentId();
        if (agentId == null) throw new BusinessException("平台客服暂未配置，请稍后再试");
        String key = "PLATFORM:" + userId;
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_message WHERE conversation_key = ?", Long.class, key);
        if (count == null || count == 0) {
            insertMessage(agentId, userId, null, PLATFORM_AUTO_REPLY, "TEXT", key, "PLATFORM", null, null, null, null);
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("conversationKey", key);
        row.put("peerId", agentId);
        row.put("nickname", "平台客服");
        row.put("shopId", null);
        row.put("autoReply", PLATFORM_AUTO_REPLY);
        return row;
    }

    /** 买家在平台会话发言且暂无平台值守时，自动补一条时效说明（10 分钟最多一次） */
    public void ensurePlatformAutoReply(Long buyerId, Long agentId) {
        long now = System.currentTimeMillis();
        Long last = platformAutoReplyAt.get(buyerId);
        if (last != null && now - last < 600_000L) return;
        platformAutoReplyAt.put(buyerId, now);
        String key = "PLATFORM:" + buyerId;
        Long recent = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM chat_message WHERE conversation_key = ? AND sender_role = 'PLATFORM'
                  AND created_at >= DATE_SUB(NOW(), INTERVAL 10 MINUTE)
                """, Long.class, key);
        if (recent != null && recent > 0) return;
        insertMessage(agentId, buyerId, null, PLATFORM_AUTO_REPLY, "TEXT", key, "PLATFORM", null, null, null, null);
    }

    public List<Long> conversationPeerIds(Long viewerId, String key) {
        if (key == null) return new ArrayList<>();
        if (key.startsWith("SHOP:")) {
            Long shopId = parseShopId(key);
            if (shopId == null) return new ArrayList<>();
            if (isShopMember(viewerId, shopId)) {
                Long buyer = parseTailId(key);
                return buyer == null ? new ArrayList<>() : List.of(buyer);
            }
            return shopAgentIds(shopId);
        }
        if (key.startsWith("PLATFORM:")) {
            if (isPlatformUser(viewerId)) {
                Long buyer = parseTailId(key);
                return buyer == null ? new ArrayList<>() : List.of(buyer);
            }
            return platformAgentIds();
        }
        return new ArrayList<>();
    }

    public boolean isShopSide(Long userId, String key) {
        if (key != null && key.startsWith("SHOP:")) {
            Long shopId = parseShopId(key);
            return shopId != null && isShopMember(userId, shopId);
        }
        return key != null && key.startsWith("PLATFORM:") && isPlatformUser(userId);
    }

    private Map<String, Object> buildContext(String type, Long id, Long shopId, Long viewerId, Long subOrderId) {
        if ("PRODUCT".equals(type)) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT p.id, p.name, p.main_image AS mainImage, p.shop_id AS shopId, s.shop_name AS shopName,
                           COALESCE((SELECT MIN(ps.price) FROM product_sku ps WHERE ps.spu_id = p.id AND ps.status = 'ACTIVE'), 0) AS price,
                           p.status
                    FROM product_spu p JOIN shop s ON s.id = p.shop_id WHERE p.id = ?
                    """, id);
            if (rows.isEmpty()) return null;
            Map<String, Object> row = new LinkedHashMap<>(rows.get(0));
            if (shopId != null && !shopId.equals(((Number) row.get("shopId")).longValue())) return null;
            return row;
        }
        if ("ORDER".equals(type)) {
            if (subOrderId != null) {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                        SELECT os.order_id AS id, os.order_no AS orderNo, os.status,
                               om.user_id AS buyerId, os.payable_amount AS paidAmount,
                               os.payable_amount AS payableAmount, os.shop_id AS shopId, os.shop_name AS shopName,
                               (SELECT oi.spu_name FROM order_item oi WHERE oi.sub_order_id = os.id ORDER BY oi.id LIMIT 1) AS name,
                               (SELECT oi.image_url FROM order_item oi WHERE oi.sub_order_id = os.id ORDER BY oi.id LIMIT 1) AS imageUrl,
                               (SELECT COUNT(*) FROM order_sub x WHERE x.order_id = os.order_id) AS shopCount,
                               os.id AS subOrderId
                        FROM order_sub os JOIN order_main om ON om.id = os.order_id
                        WHERE os.id = ?
                        """, subOrderId);
                if (rows.isEmpty()) return null;
                Map<String, Object> row = new LinkedHashMap<>(rows.get(0));
                if (!isPlatformUser(viewerId) && !viewerId.equals(((Number) row.get("buyerId")).longValue())) {
                    return null;
                }
                if (shopId != null && !shopId.equals(((Number) row.get("shopId")).longValue())) return null;
                return row;
            }
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT o.id, o.order_no AS orderNo, o.status, o.user_id AS buyerId,
                           o.paid_amount AS paidAmount, o.payable_amount AS payableAmount,
                           (SELECT oi.spu_name FROM order_item oi WHERE oi.order_id = o.id ORDER BY oi.id LIMIT 1) AS name,
                           (SELECT oi.image_url FROM order_item oi WHERE oi.order_id = o.id ORDER BY oi.id LIMIT 1) AS imageUrl,
                           (SELECT COUNT(*) FROM order_sub os WHERE os.order_id = o.id) AS shopCount
                    FROM order_main o WHERE o.id = ?
                    """, id);
            if (rows.isEmpty()) return null;
            Map<String, Object> row = new LinkedHashMap<>(rows.get(0));
            if (!isPlatformUser(viewerId) && !viewerId.equals(((Number) row.get("buyerId")).longValue())) {
                return null;
            }
            if (shopId != null) {
                Long inShop = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM order_sub WHERE order_id = ? AND shop_id = ?", Long.class, id, shopId);
                if (inShop == null || inShop == 0) return null;
                row.put("shopId", shopId);
            }
            return row;
        }
        return null;
    }

    private void rateLimit(Long userId) {
        long now = System.currentTimeMillis();
        Deque<Long> window = sendWindow.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > RATE_LIMIT_WINDOW_MS) window.pollFirst();
            if (window.size() >= RATE_LIMIT_COUNT) {
                throw new BusinessException(429, "发送太频繁，请稍后再试（10 秒内最多 5 条）");
            }
            window.addLast(now);
        }
    }

    private RiskScan scanOffsite(String text, boolean enabled) {
        if (!enabled || text == null || text.isEmpty()) return new RiskScan(text, null);
        String content = text;
        boolean hit = false;
        Matcher phone = PHONE.matcher(content);
        if (phone.find()) {
            content = phone.replaceAll("$1****$2");
            hit = true;
        }
        Matcher wx = WECHAT.matcher(content);
        if (wx.find()) {
            content = wx.replaceAll("$1：已隐藏");
            hit = true;
        }
        Matcher qq = QQ.matcher(content);
        if (qq.find()) {
            content = qq.replaceAll("$1：已隐藏");
            hit = true;
        }
        Matcher url = URL.matcher(content);
        if (url.find()) {
            content = url.replaceAll("[外部链接已拦截]");
            hit = true;
        }
        Matcher offsite = OFFSITE.matcher(text);
        if (offsite.find()) hit = true;
        String warning = hit ? "系统检测到站外联系方式或转账引导，已做打码/拦截。请仅在本平台沟通与付款，脱离平台交易不受平台保障。" : null;
        return new RiskScan(content, warning);
    }

    private record RiskScan(String content, String warning) { }

    private Map<String, Object> loadShop(Long shopId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT s.id AS shopId, s.shop_name AS shopName, m.user_id AS ownerId
                FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                """, shopId);
        if (rows.isEmpty()) throw new BusinessException(404, "店铺不存在");
        return rows.get(0);
    }

    private Long shopOwnerId(Long shopId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT m.user_id AS ownerId FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                """, shopId);
        return rows.isEmpty() || rows.get(0).get("ownerId") == null ? null : ((Number) rows.get(0).get("ownerId")).longValue();
    }

    private List<Long> shopIdsForUser(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT shop_id FROM (
                    SELECT ss.shop_id FROM shop_staff ss
                    JOIN sys_role_permission rp
                      ON rp.role_id = ss.role_id
                      OR FIND_IN_SET(rp.role_id, REPLACE(REPLACE(COALESCE(ss.extra_role_ids, ''), '[', ''), ']', '')) > 0
                    JOIN sys_permission p ON p.id = rp.permission_id AND p.code = 'shop:service:manage'
                    WHERE ss.user_id = ? AND ss.status = 'ACTIVE'
                    UNION
                    SELECT s.id AS shop_id FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE m.user_id = ?
                ) t WHERE shop_id IS NOT NULL
                """, Long.class, userId, userId);
    }

    /** 店主或拥有客服权限（shop:service:manage）的店员才能接待店铺会话 */
    private boolean isShopMember(Long userId, Long shopId) {
        if (userId == null || shopId == null) return false;
        Integer n = jdbcTemplate.queryForObject("""
                SELECT (SELECT COUNT(*) FROM shop s JOIN merchant m ON m.id = s.merchant_id
                        WHERE s.id = ? AND m.user_id = ?)
                     + (SELECT COUNT(DISTINCT ss.id) FROM shop_staff ss
                        JOIN sys_role_permission rp
                          ON rp.role_id = ss.role_id
                          OR FIND_IN_SET(rp.role_id, REPLACE(REPLACE(COALESCE(ss.extra_role_ids, ''), '[', ''), ']', '')) > 0
                        JOIN sys_permission p ON p.id = rp.permission_id AND p.code = 'shop:service:manage'
                        WHERE ss.shop_id = ? AND ss.user_id = ? AND ss.status = 'ACTIVE')
                """, Integer.class, shopId, userId, shopId, userId);
        return n != null && n > 0;
    }

    private boolean isAnyShopStaff(Long userId, Long shopId) {
        if (userId == null || shopId == null) return false;
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM shop_staff WHERE shop_id = ? AND user_id = ? AND status = 'ACTIVE'",
                Long.class, shopId, userId);
        return n != null && n > 0;
    }

    private boolean isPlatformUser(Long userId) {
        if (userId == null) return false;
        Long n = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                WHERE ur.user_id = ? AND r.scope = 'PLATFORM'
                """, Long.class, userId);
        return n != null && n > 0;
    }

    private Long platformAgentId() {
        List<Long> rows = jdbcTemplate.queryForList("""
                SELECT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                JOIN sys_user u ON u.id = ur.user_id
                WHERE r.scope = 'PLATFORM' AND u.status = 'NORMAL'
                ORDER BY FIELD(r.code, 'SUPER_ADMIN', 'ADMIN', 'PLATFORM_OPERATOR', 'PLATFORM_FINANCE'), ur.user_id
                LIMIT 1
                """, Long.class);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<Long> platformAgentIds() {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id
                JOIN sys_user u ON u.id = ur.user_id
                WHERE r.scope = 'PLATFORM' AND u.status = 'NORMAL'
                """, Long.class);
    }

    private List<Long> shopAgentIds(Long shopId) {
        List<Long> ids = new ArrayList<>();
        Long owner = shopOwnerId(shopId);
        if (owner != null) ids.add(owner);
        // 仅推送给真正有客服接待权限的店员，普通店员不能收到会话内容
        ids.addAll(jdbcTemplate.queryForList("""
                SELECT DISTINCT ss.user_id FROM shop_staff ss
                JOIN sys_role_permission rp
                  ON rp.role_id = ss.role_id
                  OR FIND_IN_SET(rp.role_id, REPLACE(REPLACE(COALESCE(ss.extra_role_ids, ''), '[', ''), ']', '')) > 0
                JOIN sys_permission p ON p.id = rp.permission_id AND p.code = 'shop:service:manage'
                WHERE ss.shop_id = ? AND ss.status = 'ACTIVE'
                """, Long.class, shopId));
        return ids.stream().distinct().toList();
    }

    private String shopKey(Long shopId, Long buyerId) {
        return "SHOP:" + shopId + ":" + buyerId;
    }

    private String dmKey(Long a, Long b) {
        return "DM:" + Math.min(a, b) + ":" + Math.max(a, b);
    }

    private Long parseShopId(String key) {
        String[] parts = key.split(":");
        if (parts.length < 3) return null;
        try { return Long.valueOf(parts[1]); } catch (Exception e) { return null; }
    }

    private Long parseTailId(String key) {
        int idx = key.lastIndexOf(':');
        if (idx < 0) return null;
        try { return Long.valueOf(key.substring(idx + 1)); } catch (Exception e) { return null; }
    }

    private String shopSideRole(String key) {
        return key != null && key.startsWith("SHOP:") ? "SHOP" : "";
    }

    private Long userIdOrZero(Long userId) {
        return userId == null ? 0L : userId;
    }
}
