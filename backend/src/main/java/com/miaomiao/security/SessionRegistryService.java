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
        return "mm:device:" + userId + ":" + SessionTokenService.hash(sid);
    }

    private String kickedKey(Long userId, String sid) {
        return "mm:kicked:" + userId + ":" + SessionTokenService.hash(sid);
    }

    private String tokenKey(String type, String sid) {
        String prefix = "ADMIN".equals(type) ? "mm:token:admin:" : "mm:token:mall:";
        return prefix + SessionTokenService.hash(sid);
    }

    public void register(Long userId, String sid, String type, boolean remember, String ip, String userAgent) {
        register(userId, sid, type, remember, 30, ip, userAgent);
    }

    public void register(Long userId, String sid, String type, boolean remember, int rememberDays,
                         String ip, String userAgent) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("deviceId", SessionTokenService.hash(sid));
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
                String deviceId = String.valueOf(m.get("deviceId"));
                m.put("current", deviceId.equals(SessionTokenService.hash(currentSid)));
                m.put("device", deviceLabel(String.valueOf(m.getOrDefault("userAgent", ""))));
                result.add(m);
            }
        } catch (Exception ignored) {
        }
        result.sort(Comparator.comparing(m -> String.valueOf(m.getOrDefault("loginAt", "")), Comparator.reverseOrder()));
        return result;
    }

    public void kick(Long userId, String sid) {
        kickDevice(userId, SessionTokenService.hash(sid));
    }

    /** 按设备ID（不可逆哈希）踢下线，并真实删除对应端 token */
    public void kickDevice(Long userId, String deviceId) {
        try {
            String val = redis.opsForValue().get("mm:device:" + userId + ":" + deviceId);
            String type = "MALL";
            if (val != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = objectMapper.readValue(val, Map.class);
                type = String.valueOf(m.getOrDefault("type", "MALL"));
            }
            redis.delete("mm:device:" + userId + ":" + deviceId);
            redis.delete(tokenKey(type, deviceId));
            // tokenKey 传哈希后会被二次 hash；同时删除以哈希值为原始 token 的两种可能键
            redis.delete("mm:token:admin:" + deviceId);
            redis.delete("mm:token:mall:" + deviceId);
            redis.opsForValue().set("mm:kicked:" + userId + ":" + deviceId, "1", KICK_TTL);
        } catch (Exception ignored) {
        }
    }

    /** 只清理当前端（ADMIN/MALL）的其它设备，避免前台退出把后台也踢掉 */
    public void kickAllExcept(Long userId, String keepSid, String keepType) {
        try {
            Set<String> keys = redis.keys("mm:device:" + userId + ":*");
            if (keys == null) return;
            String keepHash = SessionTokenService.hash(keepSid);
            for (String key : keys) {
                String deviceId = key.substring(key.lastIndexOf(':') + 1);
                if (keepHash.equals(deviceId)) continue;
                String val = redis.opsForValue().get(key);
                if (val != null) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = objectMapper.readValue(val, Map.class);
                    if (keepType != null && !keepType.equals(String.valueOf(m.get("type")))) continue;
                }
                kickDevice(userId, deviceId);
            }
        } catch (Exception ignored) {
        }
    }

    public void kickAllExcept(Long userId, String keepSid) {
        kickAllExcept(userId, keepSid, null);
    }

    public boolean isCurrentDevice(Long userId, String deviceId, String currentSid) {
        return deviceId != null && deviceId.equals(SessionTokenService.hash(currentSid));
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