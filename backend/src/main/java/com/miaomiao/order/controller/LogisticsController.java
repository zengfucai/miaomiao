package com.miaomiao.order.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/orders")
public class LogisticsController {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build();
    private static final DateTimeFormatter PROVIDER_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @GetMapping("/{orderId}/deliveries/{deliveryId}/track")
    public ApiResponse<Map<String, Object>> track(@PathVariable Long orderId, @PathVariable Long deliveryId) {
        Long userId = AuthContext.currentUserId();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT d.id, d.carrier, d.tracking_no, d.status
                FROM order_delivery d JOIN order_main o ON o.id = d.order_id
                WHERE d.id = ? AND d.order_id = ? AND o.user_id = ?
                """, deliveryId, orderId, userId);
        if (rows.isEmpty()) throw new BusinessException(404, "物流包裹不存在");
        Map<String, Object> delivery = rows.get(0);
        String carrier = Objects.toString(delivery.get("carrier"), "");
        String trackingNo = Objects.toString(delivery.get("tracking_no"), "");

        boolean synced = false;
        List<Map<String, Object>> tracks = fetchFromProvider(carrier, trackingNo);
        if (!tracks.isEmpty()) {
            jdbcTemplate.update("DELETE FROM order_logistics_trace WHERE delivery_id = ?", deliveryId);
            for (Map<String, Object> t : tracks) {
                jdbcTemplate.update("""
                        INSERT INTO order_logistics_trace(delivery_id, trace_time, description, location)
                        VALUES(?, ?, ?, ?)
                        """, deliveryId, t.get("traceTime"), t.get("description"), t.get("location"));
            }
            synced = true;
            if ("DELIVERED".equals(Objects.toString(delivery.get("status"), "")) || isDelivered(tracks)) {
                jdbcTemplate.update("UPDATE order_delivery SET status = 'DELIVERED', delivered_at = COALESCE(delivered_at, NOW()) WHERE id = ?", deliveryId);
            }
        } else {
            List<Map<String, Object>> dbRows = jdbcTemplate.queryForList("""
                    SELECT trace_time AS traceTime, description, location
                    FROM order_logistics_trace WHERE delivery_id = ? ORDER BY trace_time DESC, id DESC
                    """, deliveryId);
            tracks = new ArrayList<>();
            for (Map<String, Object> r : dbRows) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("traceTime", r.get("traceTime"));
                item.put("description", r.get("description"));
                item.put("location", r.get("location"));
                tracks.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deliveryId", deliveryId);
        result.put("carrier", carrier);
        result.put("trackingNo", trackingNo);
        result.put("synced", synced);
        result.put("tracks", tracks);
        return ApiResponse.ok(result);
    }

    private List<Map<String, Object>> fetchFromProvider(String carrier, String trackingNo) {
        String type = carrierCode(carrier);
        if (type == null || trackingNo == null || trackingNo.isBlank()) return List.of();
        try {
            String url = "https://www.kuaidi100.com/query?type=" + encode(type) + "&postid=" + encode(trackingNo.trim());
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", "Mozilla/5.0 MiaomiaoLogistics/1.0")
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) return List.of();
            JsonNode root = objectMapper.readTree(resp.body());
            if (!"200".equals(root.path("status").asText())) return List.of();
            JsonNode data = root.path("data");
            if (!data.isArray()) return List.of();
            List<Map<String, Object>> list = new ArrayList<>();
            for (JsonNode n : data) {
                String timeText = n.path("ftime").asText(n.path("time").asText(""));
                String context = n.path("context").asText("");
                if (context.isBlank()) continue;
                LocalDateTime parsed = null;
                try {
                    if (!timeText.isBlank()) parsed = LocalDateTime.parse(timeText.trim(), PROVIDER_TIME);
                } catch (Exception ignored) {
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("traceTime", parsed == null ? timeText : parsed);
                item.put("description", context);
                item.put("location", n.path("location").asText(""));
                list.add(item);
            }
            // 物流商通常按时间倒序返回，前端统一按最新在前展示
            return list;
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean isDelivered(List<Map<String, Object>> tracks) {
        if (tracks.isEmpty()) return false;
        String text = Objects.toString(tracks.get(0).get("description"), "");
        return text.contains("已签收") || text.contains("已妥投") || text.contains("代收");
    }

    private String carrierCode(String carrier) {
        String c = carrier == null ? "" : carrier.trim().toLowerCase(Locale.ROOT);
        if (c.contains("顺丰") || c.equals("sf")) return "shunfeng";
        if (c.contains("圆通") || c.equals("yto")) return "yuantong";
        if (c.contains("中通") || c.equals("zto")) return "zhongtong";
        if (c.contains("申通") || c.equals("sto")) return "shentong";
        if (c.contains("韵达") || c.equals("yunda")) return "yunda";
        if (c.contains("极兔") || c.equals("j&t")) return "jtexpress";
        if (c.contains("京东") || c.equals("jd")) return "jd";
        if (c.contains("邮政") || c.contains("ems")) return "ems";
        return null;
    }

    private String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}