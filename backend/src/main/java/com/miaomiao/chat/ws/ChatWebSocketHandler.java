package com.miaomiao.chat.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.chat.service.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 聊天与通知 WebSocket 处理器：
 * - 客户端发送 {"type":"CHAT","toUserId":2,"content":"你好","shopId":1} 或 {"type":"PING"}
 * - 服务端推送 {"type":"CHAT","data":{...}}（接收方）、{"type":"ACK","data":{...}}（发送方）、
 *   {"type":"NOTIFICATION","data":{...}}（站内通知）、{"type":"CONNECTED",...}、{"type":"PONG"}
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private final ChatService chatService;
    private final ObjectMapper objectMapper;
    private final Map<Long, Set<WebSocketSession>> sessions = new ConcurrentHashMap<>();
    private static final Set<Long> ONLINE_USERS = ConcurrentHashMap.newKeySet();
    private static final Map<Long, Long> LAST_SEEN = new ConcurrentHashMap<>();
    private static final long ONLINE_TTL_MS = 75_000L;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Long userId = userId(session);
        if (userId == null) { session.close(CloseStatus.NOT_ACCEPTABLE); return; }
        sessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
        ONLINE_USERS.add(userId);
        LAST_SEEN.put(userId, System.currentTimeMillis());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "CONNECTED");
        payload.put("userId", userId);
        payload.put("chatUnread", chatService.unreadTotal(userId));
        sendRaw(session, payload);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Long userId = userId(session);
        if (userId == null) { session.close(CloseStatus.NOT_ACCEPTABLE); return; }
        JsonNode node;
        try { node = objectMapper.readTree(message.getPayload()); }
        catch (Exception e) { sendError(session, "消息格式不正确"); return; }
        LAST_SEEN.put(userId, System.currentTimeMillis());
        String type = node.path("type").asText("").toUpperCase();
        if ("PING".equals(type)) {
            sendRaw(session, Map.of("type", "PONG", "ts", System.currentTimeMillis()));
            return;
        }
        if ("READ".equals(type)) {
            String conversationKey = node.hasNonNull("conversationKey") ? node.get("conversationKey").asText() : null;
            Long peerId = node.hasNonNull("peerId") ? node.get("peerId").asLong() : null;
            if (conversationKey != null && !conversationKey.isBlank()) {
                chatService.markRead(userId, conversationKey);
            } else if (peerId != null) {
                chatService.markRead(userId, peerId);
            }
            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("type", "READ_ACK");
            ack.put("peerId", peerId == null ? 0 : peerId);
            ack.put("conversationKey", conversationKey);
            sendRaw(session, ack);
            return;
        }
        if (!"CHAT".equals(type)) {
            sendError(session, "不支持的消息类型"); return;
        }
        try {
            Long toUserId = node.hasNonNull("toUserId") ? node.get("toUserId").asLong() : null;
            Long shopId = node.hasNonNull("shopId") ? node.get("shopId").asLong() : null;
            Long contextId = node.hasNonNull("contextId") ? node.get("contextId").asLong() : null;
            String conversationKey = node.hasNonNull("conversationKey") ? node.get("conversationKey").asText() : null;
            String contextType = node.hasNonNull("contextType") ? node.get("contextType").asText() : null;
            String content = node.path("content").asText("");
            String msgType = node.path("msgType").asText("TEXT");
            Map<String, Object> saved = chatService.sendMessage(userId, toUserId, shopId, content, msgType,
                    contextId, contextType, conversationKey);
            pushChat(saved);
        } catch (Exception e) {
            log.warn("WebSocket 发送消息失败 userId={}: {}", userId, e.getMessage());
            sendError(session, e.getMessage() == null ? "发送失败" : e.getMessage());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = userId(session);
        if (userId == null) return;
        Set<WebSocketSession> set = sessions.get(userId);
        if (set != null) {
            set.remove(session);
            if (set.isEmpty()) {
                sessions.remove(userId);
                ONLINE_USERS.remove(userId);
                LAST_SEEN.remove(userId);
            }
        }
    }

    /** 退出登录时关闭该账号全部标签页/终端的聊天连接，避免退出后仍显示在线 */
    public void closeUser(Long userId) {
        if (userId == null) return;
        Set<WebSocketSession> set = sessions.remove(userId);
        ONLINE_USERS.remove(userId);
        LAST_SEEN.remove(userId);
        if (set == null) return;
        for (WebSocketSession session : set) {
            try { session.close(CloseStatus.NORMAL); } catch (Exception ignored) { /* ignore */ }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        afterConnectionClosed(session, CloseStatus.SERVER_ERROR);
    }

    /** 推送聊天消息：会话内其他接待人收 CHAT，发送方收 ACK（多端/多标签页均可收到） */
    public void pushChat(Map<String, Object> msg) {
        Long senderId = ((Number) msg.get("senderId")).longValue();
        Long receiverId = ((Number) msg.get("receiverId")).longValue();
        String key = (String) msg.get("conversationKey");
        Set<Long> targets = new java.util.LinkedHashSet<>();
        if (key != null) targets.addAll(chatService.conversationPeerIds(senderId, key));
        targets.add(receiverId);
        targets.remove(senderId);
        for (Long target : targets) {
            if (target != null) pushToUser(target, Map.of("type", "CHAT", "data", msg));
        }
        pushToUser(senderId, Map.of("type", "ACK", "data", msg));
    }

    /** 推送站内通知 */
    public void pushNotification(Long userId, Map<String, Object> notification) {
        if (userId == null) return;
        Map<String, Object> data = new LinkedHashMap<>(notification);
        data.put("unreadCount", chatService.unreadTotal(userId));
        pushToUser(userId, Map.of("type", "NOTIFICATION", "data", data));
    }

    /** 向用户所有在线连接推送消息，返回送达的连接数 */
    public int pushToUser(Long userId, Map<String, Object> payload) {
        if (userId == null) return 0;
        Set<WebSocketSession> set = sessions.get(userId);
        if (set == null || set.isEmpty()) return 0;
        int sent = 0;
        for (WebSocketSession session : set) {
            if (sendRaw(session, payload)) sent++;
        }
        return sent;
    }

    /** 供客服会话接口判断对方是否在线；断线后立即移除，避免绿点滞留 */
    public static boolean isUserOnline(Long userId) {
        if (userId == null || !ONLINE_USERS.contains(userId)) return false;
        Long seen = LAST_SEEN.get(userId);
        if (seen == null) return false;
        return System.currentTimeMillis() - seen <= ONLINE_TTL_MS;
    }

    public boolean isOnline(Long userId) {
        Set<WebSocketSession> set = sessions.get(userId);
        return set != null && !set.isEmpty();
    }

    private boolean sendRaw(WebSocketSession session, Map<String, Object> payload) {
        try {
            String text = objectMapper.writeValueAsString(payload);
            synchronized (session) {
                if (!session.isOpen()) return false;
                session.sendMessage(new TextMessage(text));
            }
            return true;
        } catch (Exception e) {
            log.debug("WebSocket 推送失败 session={}: {}", session.getId(), e.getMessage());
            return false;
        }
    }

    private void sendError(WebSocketSession session, String message) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("type", "ERROR");
        err.put("message", message);
        sendRaw(session, err);
    }

    private Long userId(WebSocketSession session) {
        Object v = session.getAttributes().get("userId");
        if (v instanceof Long l) return l;
        if (v != null) { try { return Long.valueOf(v.toString()); } catch (Exception ignored) {} }
        return null;
    }
}