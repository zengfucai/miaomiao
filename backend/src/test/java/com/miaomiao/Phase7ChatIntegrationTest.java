package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.operation.service.OperationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 阶段 7 二期集成测试（真实随机端口 + 真实 WebSocket）：
 * 握手鉴权、WebSocket 实时聊天收发/ACK、REST 会话与已读、REST 发送实时推送、站内通知实时推送、未登录拒绝握手。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class Phase7ChatIntegrationTest {

    @LocalServerPort int port;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired OperationService operationService;

    private String uniq(String p) { return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }

    private record Session(HttpClient client, String jsid, long userId, String username) {}

    private Session newSession(String prefix) throws Exception {
        String username = uniq(prefix);
        CookieManager cm = new CookieManager();
        HttpClient client = HttpClient.newBuilder().cookieHandler(cm).connectTimeout(Duration.ofSeconds(5)).build();
        String reg = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "Passw0rd123", "nickname", username, "roleType", "BUYER"));
        HttpResponse<String> r1 = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/register"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(reg)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r1.statusCode(), "register failed: " + r1.body());
        String login = objectMapper.writeValueAsString(Map.of("username", username, "password", "Passw0rd123"));
        HttpResponse<String> r2 = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(login)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r2.statusCode(), "login failed: " + r2.body());
        String jsid = cm.getCookieStore().getCookies().stream()
                .filter(c -> "JSESSIONID".equals(c.getName())).map(java.net.HttpCookie::getValue).findFirst().orElse(null);
        assertNotNull(jsid, "JSESSIONID cookie missing");
        long userId = objectMapper.readTree(r2.body()).path("data").path("userId").asLong();
        assertTrue(userId > 0);
        return new Session(client, jsid, userId, username);
    }

    private class WsClient implements WebSocket.Listener {
        final BlockingQueue<String> inbox = new LinkedBlockingQueue<>();
        final StringBuilder buf = new StringBuilder();
        WebSocket ws;

        WsClient(Session s, boolean auth) throws Exception {
            WebSocket.Builder b = HttpClient.newHttpClient().newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5));
            if (auth) b.header("Cookie", "JSESSIONID=" + s.jsid());
            ws = b.buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/chat"), this).get(5, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buf.append(data);
            if (last) { inbox.add(buf.toString()); buf.setLength(0); }
            webSocket.request(1);
            return null;
        }

        void send(String json) throws Exception {
            ws.sendText(json, true).get(5, TimeUnit.SECONDS);
        }

        JsonNode awaitType(String type, long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                String text = inbox.poll(Math.max(10, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (text == null) break;
                JsonNode node = objectMapper.readTree(text);
                if (type.equals(node.path("type").asText())) return node;
            }
            fail("未在 " + timeoutMs + "ms 内收到 WebSocket 消息类型 " + type);
            return null;
        }
    }

    private HttpResponse<String> api(Session s, String method, String path, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (s != null && s.client() != null) {
            // HttpClient 已带 CookieManager，无需手动设置 Cookie
        }
        if (body != null) b.header("Content-Type", "application/json");
        if ("GET".equals(method)) b.GET();
        else b.POST(body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
        return s.client().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void realtimeChatAndNotificationPush_andAuthGuards() throws Exception {
        Session alice = newSession("wsalice");
        Session bob = newSession("wsbob");
        WsClient aliceWs = null, bobWs = null;
        try {
            // 未登录握手被拒绝
            Exception unauth = assertThrows(Exception.class, () -> new WsClient(bob, false));
            Throwable root = unauth;
            WebSocketHandshakeException handshake = null;
            while (root != null) {
                if (root instanceof WebSocketHandshakeException w) { handshake = w; break; }
                root = root.getCause();
            }
            assertNotNull(handshake, "未登录应握手失败，实际: " + unauth);
            assertTrue(handshake.getResponse().statusCode() >= 400,
                    "未登录握手状态码应 >=400，实际: " + handshake.getResponse().statusCode());

            // 连接并收到 CONNECTED
            bobWs = new WsClient(bob, true);
            JsonNode bobConnected = bobWs.awaitType("CONNECTED", 5000);
            assertEquals(bob.userId(), bobConnected.path("userId").asLong());
            aliceWs = new WsClient(alice, true);
            aliceWs.awaitType("CONNECTED", 5000);

            // PING/PONG
            aliceWs.send("{\"type\":\"PING\"}");
            aliceWs.awaitType("PONG", 3000);

            // Alice 通过 WebSocket 发给 Bob：Bob 实时收 CHAT，Alice 收 ACK，消息落库
            String content = "你好 Bob " + uniq("m");
            aliceWs.send(objectMapper.writeValueAsString(Map.of(
                    "type", "CHAT", "toUserId", bob.userId(), "content", content)));
            JsonNode chatToBob = bobWs.awaitType("CHAT", 5000);
            assertEquals(content, chatToBob.path("data").path("content").asText());
            assertEquals(alice.userId(), chatToBob.path("data").path("senderId").asLong());
            assertEquals(alice.username(), chatToBob.path("data").path("senderName").asText());
            long msgId = chatToBob.path("data").path("id").asLong();
            JsonNode ack = aliceWs.awaitType("ACK", 5000);
            assertEquals(msgId, ack.path("data").path("id").asLong());
            assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM chat_message WHERE id = ?", Integer.class, msgId));

            // Bob 会话列表未读 1；拉历史后自动已读，未读变 0
            JsonNode bobConvs = objectMapper.readTree(api(bob, "GET", "/api/chat/conversations", null).body()).path("data");
            boolean foundAlice = false;
            for (JsonNode c : bobConvs) {
                if (c.path("peerId").asLong() == alice.userId()) {
                    foundAlice = true;
                    assertEquals(1, c.path("unreadCount").asInt());
                    assertTrue(c.path("peerOnline").asBoolean(), "Alice 在线");
                }
            }
            assertTrue(foundAlice, "Bob 会话列表应包含 Alice");
            JsonNode history = objectMapper.readTree(api(bob, "GET", "/api/chat/messages?peerId=" + alice.userId(), null).body()).path("data");
            assertEquals(1, history.path("list").size());
            assertFalse(history.path("list").get(0).path("isMine").asBoolean());
            assertTrue(history.path("peerOnline").asBoolean());
            assertEquals(0, objectMapper.readTree(api(bob, "GET", "/api/chat/unread-count", null).body()).path("data").path("count").asLong());

            // REST 发送消息 -> Alice WebSocket 实时收到 CHAT（离线兜底通道）
            String reply = "收到啦 " + uniq("r");
            HttpResponse<String> r = api(bob, "POST", "/api/chat/messages", Map.of("toUserId", alice.userId(), "content", reply));
            assertEquals(200, r.statusCode(), r.body());
            JsonNode chatToAlice = aliceWs.awaitType("CHAT", 5000);
            assertEquals(reply, chatToAlice.path("data").path("content").asText());
            assertEquals(bob.userId(), chatToAlice.path("data").path("senderId").asLong());

            // 站内通知实时推送
            String title = "测试推送-" + uniq("n");
            operationService.notify(alice.userId(), "ORDER", title, "订单状态已更新", "ORDER", 123L);
            JsonNode noti = aliceWs.awaitType("NOTIFICATION", 5000);
            assertEquals(title, noti.path("data").path("title").asText());
            assertTrue(noti.path("data").path("unreadCount").asLong() >= 1);
            assertEquals(1, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM notification WHERE user_id = ? AND title = ?", Integer.class, alice.userId(), title));

            // 未登录访问聊天接口 401
            HttpResponse<String> noAuth = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/chat/conversations")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(401, noAuth.statusCode());

            // 自己给自己发消息被拒
            HttpResponse<String> self = api(alice, "POST", "/api/chat/messages", Map.of("toUserId", alice.userId(), "content", "self"));
            assertEquals(400, self.statusCode());

            // 空消息走 WS 返回 ERROR
            aliceWs.send(objectMapper.writeValueAsString(Map.of("type", "CHAT", "toUserId", bob.userId(), "content", "   ")));
            JsonNode err = aliceWs.awaitType("ERROR", 3000);
            assertTrue(err.path("message").asText().contains("不能为空"));
        } finally {
            if (aliceWs != null) { try { aliceWs.ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS); } catch (Exception ignored) {} }
            if (bobWs != null) { try { bobWs.ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS); } catch (Exception ignored) {} }
            for (Session s : List.of(alice, bob)) {
                jdbcTemplate.update("DELETE FROM chat_message WHERE sender_id = ? OR receiver_id = ?", s.userId(), s.userId());
                jdbcTemplate.update("DELETE FROM notification WHERE user_id = ?", s.userId());
                jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id = ?", s.userId());
                jdbcTemplate.update("DELETE FROM sys_user WHERE id = ?", s.userId());
            }
        }
    }
}