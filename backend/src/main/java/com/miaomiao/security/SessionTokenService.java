package com.miaomiao.security;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理后台独立登录令牌：与前台买家/商家使用的 HttpSession 隔离，
 * 同一浏览器同时登录管理员和买家/商家时不会互相覆盖。
 * 支持“保持登录 30 天”与“公共设备仅本次会话有效”。
 */
@Component
public class SessionTokenService {

    public static final String ADMIN_COOKIE = "MM_ADMIN_TOKEN";
    private static final Duration REMEMBER_TTL = Duration.ofDays(30);
    private static final Duration SHORT_TTL = Duration.ofHours(2);

    private record AdminSession(Long userId, Instant expiresAt) {}

    private final Map<String, AdminSession> adminTokens = new ConcurrentHashMap<>();

    public String issueAdmin(Long userId, boolean remember) {
        String token = UUID.randomUUID().toString().replace("-", "");
        Duration ttl = remember ? REMEMBER_TTL : SHORT_TTL;
        adminTokens.put(token, new AdminSession(userId, Instant.now().plus(ttl)));
        return token;
    }

    public String issueAdmin(Long userId) {
        return issueAdmin(userId, true);
    }

    public Long resolveAdmin(String token) {
        if (token == null) return null;
        AdminSession s = adminTokens.get(token);
        if (s == null) return null;
        if (s.expiresAt().isBefore(Instant.now())) {
            adminTokens.remove(token);
            return null;
        }
        return s.userId();
    }

    public void revokeAdmin(String token) {
        if (token != null) adminTokens.remove(token);
    }

    public void revokeUserTokens(Long userId) {
        if (userId == null) return;
        adminTokens.entrySet().removeIf(e -> userId.equals(e.getValue().userId()));
    }
}