package com.miaomiao.chat.controller;

import com.miaomiao.chat.service.ChatService;
import com.miaomiao.chat.ws.ChatWebSocketHandler;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;
    private final ChatWebSocketHandler chatWebSocketHandler;

    @GetMapping("/conversations")
    public ApiResponse<List<Map<String, Object>>> conversations() {
        Long userId = AuthContext.currentUserId();
        List<Map<String, Object>> list = chatService.conversations(userId);
        for (Map<String, Object> m : list) {
            String key = (String) m.get("conversationKey");
            m.put("peerOnline", chatService.conversationPeerIds(userId, key).stream()
                    .anyMatch(chatWebSocketHandler::isOnline));
        }
        return ApiResponse.ok(list);
    }

    @GetMapping("/messages")
    public ApiResponse<Map<String, Object>> messages(@RequestParam(required = false) Long peerId,
                                                     @RequestParam(required = false) String conversationKey,
                                                     @RequestParam(required = false) Long shopId,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        Long userId = AuthContext.currentUserId();
        Map<String, Object> res = chatService.history(userId, peerId, conversationKey, shopId, page, size);
        String key = (String) res.get("conversationKey");
        res.put("peerOnline", chatService.conversationPeerIds(userId, key).stream()
                .anyMatch(chatWebSocketHandler::isOnline));
        return ApiResponse.ok(res);
    }

    /** REST 兜底发送（与 WebSocket 共用同一落库与推送逻辑） */
    @PostMapping("/messages")
    public ApiResponse<Map<String, Object>> send(@RequestBody Map<String, Object> body) {
        Long userId = AuthContext.currentUserId();
        Long toUserId = longVal(body, "toUserId");
        Long shopId = longVal(body, "shopId");
        Long contextId = longVal(body, "contextId");
        String content = body == null || body.get("content") == null ? null : body.get("content").toString();
        String msgType = body == null || body.get("msgType") == null ? "TEXT" : body.get("msgType").toString();
        String contextType = body == null || body.get("contextType") == null ? null : body.get("contextType").toString();
        String conversationKey = body == null || body.get("conversationKey") == null ? null : body.get("conversationKey").toString();
        Map<String, Object> saved = chatService.sendMessage(userId, toUserId, shopId, content, msgType,
                contextId, contextType, conversationKey);
        chatWebSocketHandler.pushChat(saved);
        return ApiResponse.ok(saved);
    }

    /** 从商品/订单页进入会话时补一张上下文卡片（同会话同对象不重复建） */
    @PostMapping("/context")
    public ApiResponse<Map<String, Object>> context(@RequestBody Map<String, Object> body) {
        Long userId = AuthContext.currentUserId();
        Long shopId = longVal(body, "shopId");
        Long contextId = longVal(body, "contextId");
        Long subOrderId = longVal(body, "subOrderId");
        String contextType = body == null || body.get("contextType") == null ? null : body.get("contextType").toString();
        Map<String, Object> saved = chatService.ensureContext(userId, shopId, contextId, contextType, subOrderId);
        if (saved != null) chatWebSocketHandler.pushChat(saved);
        return ApiResponse.ok(saved);
    }

    @PostMapping("/read")
    public ApiResponse<Map<String, Object>> read(@RequestBody Map<String, Object> body) {
        Long userId = AuthContext.currentUserId();
        String key = body == null || body.get("conversationKey") == null ? null : body.get("conversationKey").toString();
        int updated;
        if (key != null && !key.isBlank()) {
            updated = chatService.markRead(userId, key);
        } else {
            Long peerId = longVal(body, "peerId");
            updated = chatService.markRead(userId, peerId);
        }
        return ApiResponse.ok(Map.of("updated", updated));
    }

    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Object>> unreadCount() {
        return ApiResponse.ok(Map.of("count", chatService.unreadTotal(AuthContext.currentUserId())));
    }

    @GetMapping("/contacts")
    public ApiResponse<List<Map<String, Object>>> contacts() {
        return ApiResponse.ok(chatService.contacts(AuthContext.currentUserId()));
    }

    @GetMapping("/shop-contact")
    public ApiResponse<Map<String, Object>> shopContact(@RequestParam Long shopId) {
        Map<String, Object> res = new LinkedHashMap<>(chatService.shopContact(shopId));
        Object agentIds = res.get("agentUserIds");
        boolean online = false;
        if (agentIds instanceof List<?> ids) {
            online = ids.stream().filter(Number.class::isInstance)
                    .map(Number.class::cast).map(Number::longValue)
                    .anyMatch(chatWebSocketHandler::isOnline);
        }
        res.remove("agentUserIds");
        res.put("online", online);
        return ApiResponse.ok(res);
    }

    /** 买家-平台客服入口；首次进入自动说明人工值守时效 */
    @GetMapping("/platform-contact")
    public ApiResponse<Map<String, Object>> platformContact() {
        Map<String, Object> res = new LinkedHashMap<>(chatService.platformContact(AuthContext.currentUserId()));
        res.put("online", chatWebSocketHandler.isOnline(((Number) res.get("peerId")).longValue()));
        return ApiResponse.ok(res);
    }

    private Long longVal(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null || body.get(key).toString().isBlank()) return null;
        try { return Long.valueOf(body.get(key).toString()); } catch (Exception e) { return null; }
    }
}
