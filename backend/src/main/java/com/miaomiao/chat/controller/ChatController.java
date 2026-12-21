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
            m.put("peerOnline", chatWebSocketHandler.isOnline(((Number) m.get("peerId")).longValue()));
        }
        return ApiResponse.ok(list);
    }

    @GetMapping("/messages")
    public ApiResponse<Map<String, Object>> messages(@RequestParam Long peerId,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        Map<String, Object> res = chatService.history(AuthContext.currentUserId(), peerId, page, size);
        res.put("peerOnline", chatWebSocketHandler.isOnline(peerId));
        return ApiResponse.ok(res);
    }

    /** REST 兜底发送（与 WebSocket 共用同一落库与推送逻辑） */
    @PostMapping("/messages")
    public ApiResponse<Map<String, Object>> send(@RequestBody Map<String, Object> body) {
        Long userId = AuthContext.currentUserId();
        Long toUserId = body == null || body.get("toUserId") == null ? null : Long.valueOf(body.get("toUserId").toString());
        Long shopId = body == null || body.get("shopId") == null || body.get("shopId").toString().isBlank()
                ? null : Long.valueOf(body.get("shopId").toString());
        String content = body == null || body.get("content") == null ? null : body.get("content").toString();
        String msgType = body == null || body.get("msgType") == null ? "TEXT" : body.get("msgType").toString();
        Map<String, Object> saved = chatService.sendMessage(userId, toUserId, shopId, content, msgType);
        // REST 发送者不会收到 WebSocket ACK，因此统一向接收方实时推送
        Long receiverId = ((Number) saved.get("receiverId")).longValue();
        chatWebSocketHandler.pushToUser(receiverId, Map.of("type", "CHAT", "data", saved));
        return ApiResponse.ok(saved);
    }

    @PostMapping("/read")
    public ApiResponse<Map<String, Object>> read(@RequestBody Map<String, Object> body) {
        Long peerId = body == null || body.get("peerId") == null ? null : Long.valueOf(body.get("peerId").toString());
        int updated = chatService.markRead(AuthContext.currentUserId(), peerId);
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
        Long uid = ((Number) res.get("userId")).longValue();
        res.put("online", chatWebSocketHandler.isOnline(uid));
        return ApiResponse.ok(res);
    }
}