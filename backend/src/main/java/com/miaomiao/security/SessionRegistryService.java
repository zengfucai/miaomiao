package com.miaomiao.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 登录设备/会话登记：用于“设备管理、踢下线”。
 * 仅作为会话索引记录，真正失效依赖 Spring Session / SessionTokenService + kicked 标记。
 */
@Service
@RequiredArgsConstructor
public class SessionRegistryService {

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    private static final Duration SHORT_TTL = Duration.ofHours(2);
    private static final Duration KICK_TTL = Duration.ofDays(31);

    private String sessionKey(Long userId, String sid) {
        return "mm:device:" + userId + ":" + sid;
    }

    private String kickedKey(Long userId, String sid) {
        return "mm:kicked:" + userId + ":" + sid;
    }

    public void register(Long userId, String sid, String type, boolean remember, String ip, String userAgent) {
        register(userId, sid, type, remember, 30, ip, userAgent);
    }

    public void register(Long userId, String sid, String type, boolean remember, int rememberDays,
                         String ip, String userAgent) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("sid", sid);
            data.put("type", type);
            data.put("remember", remember);
            data.put("rememberDays", remember ? rememberDays : 0);
            data.put("ip", ip);
            data.put("userAgent", userAgent);
            data.put("device", deviceLabel(userAgent));
            data.put("loginAt", LocalDateTime.now().toString());
            int days = Math.max(1, Math.min(rememberDays <= 0 ? 30 : rememberDays, 365));
            Duration ttl = remember ? Duration.ofDays(days) : SHORT_TTL;
            redis.opsForValue().set(sessionKey(userId, sid), objectMapper.writeValueAsString(data), ttl);
        } catch (Exception ignored) {
            // 设备登记失败不影响正常登录
        }
    }

    public void touchCurrent(HttpServletRequest request, Long userId, String sid, String type) {
        try {
            String key = sessionKey(userId, sid);
            String val = redis.opsForValue().get(key);
            if (val == null) {
                register(userId, sid, type, true, WebUtils.currentIp(), request.getHeader("User-Agent"));
            }
        } catch (Exception ignored) {
        }
    }

    public List<Map<String, Object>> list(Long userId, String currentSid) {
        List<Map<String, Object>> result = new ArrayList<>();
        try {
            Set<String> keys = redis.keys("mm:device:" + userId + ":*");
            if (keys == null) return result;
            for (String key : keys) {
                String val = redis.opsForValue().get(key);
                if (val == null) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> m = objectMapper.readValue(val, Map.class);
                String sid = String.valueOf(m.get("sid"));
                m.put("current", sid.equals(currentSid));
                m.put("device", deviceLabel(String.valueOf(m.getOrDefault("userAgent", ""))));
                result.add(m);
            }
        } catch (Exception ignored) {
        }
        result.sort(Comparator.comparing(m -> String.valueOf(m.getOrDefault("loginAt", "")), Comparator.reverseOrder()));
        return result;
    }

    public void kick(Long userId, String sid) {
        try {
            redis.delete(sessionKey(userId, sid));
            redis.opsForValue().set(kickedKey(userId, sid), "1", KICK_TTL);
        } catch (Exception ignored) {
        }
    }

    public void kickAllExcept(Long userId, String keepSid) {
        try {
            Set<String> keys = redis.keys("mm:device:" + userId + ":*");
            if (keys == null) return;
            for (String key : keys) {
                String sid = key.substring(key.lastIndexOf(':') + 1);
                if (!sid.equals(keepSid)) kick(userId, sid);
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isKicked(Long userId, String sid) {
        if (userId == null || sid == null) return false;
        try {
            return Boolean.TRUE.equals(redis.hasKey(kickedKey(userId, sid)));
        } catch (Exception e) {
            return false;
        }
    }

    private String deviceLabel(String ua) {
        if (ua == null || ua.isBlank()) return "未知设备";
        String lower = ua.toLowerCase();
        String os = lower.contains("windows") ? "Windows 电脑"
                : lower.contains("mac os") ? "macOS 电脑"
                : lower.contains("android") ? "Android 手机"
                : lower.contains("iphone") || lower.contains("ipad") || lower.contains("ios") ? "iPhone / iPad"
                : lower.contains("linux") ? "Linux 设备" : "其他设备";
        String browser = lower.contains("edg/") ? "Edge"
                : lower.contains("chrome/") ? "Chrome"
                : lower.contains("firefox/") ? "Firefox"
                : lower.contains("safari/") && !lower.contains("chrome/") ? "Safari"
                : "浏览器";
        return os + " · " + browser;
    }
}