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
    public static final String MALL_COOKIE = "MM_MALL_TOKEN";
    private static final Duration SHORT_TTL = Duration.ofHours(2);

    private record TokenSession(Long userId, Instant expiresAt) {}

    private final Map<String, TokenSession> adminTokens = new ConcurrentHashMap<>();
    private final Map<String, TokenSession> mallTokens = new ConcurrentHashMap<>();

    public String issueAdmin(Long userId, boolean remember) {
        return issueAdmin(userId, remember, 30);
    }

    public String issueAdmin(Long userId, boolean remember, int rememberDays) {
        String token = UUID.randomUUID().toString().replace("-", "");
        int days = Math.max(1, Math.min(rememberDays <= 0 ? 30 : rememberDays, 365));
        Duration ttl = remember ? Duration.ofDays(days) : SHORT_TTL;
        adminTokens.put(token, new TokenSession(userId, Instant.now().plus(ttl)));
        return token;
    }

    public String issueMall(Long userId, int rememberDays) {
        String token = UUID.randomUUID().toString().replace("-", "");
        int days = Math.max(1, Math.min(rememberDays <= 0 ? 30 : rememberDays, 365));
        mallTokens.put(token, new TokenSession(userId, Instant.now().plus(Duration.ofDays(days))));
        return token;
    }

    public Long resolveAdmin(String token) {
        return resolve(adminTokens, token);
    }

    public Long resolveMall(String token) {
        return resolve(mallTokens, token);
    }

    private Long resolve(Map<String, TokenSession> tokens, String token) {
        if (token == null) return null;
        TokenSession s = tokens.get(token);
        if (s == null) return null;
        if (s.expiresAt().isBefore(Instant.now())) {
            tokens.remove(token);
            return null;
        }
        return s.userId();
    }

    public void revokeAdmin(String token) {
        if (token != null) adminTokens.remove(token);
    }

    public void revokeMall(String token) {
        if (token != null) mallTokens.remove(token);
    }

    public void revokeUserTokens(Long userId) {
        if (userId == null) return;
        adminTokens.entrySet().removeIf(e -> userId.equals(e.getValue().userId()));
        mallTokens.entrySet().removeIf(e -> userId.equals(e.getValue().userId()));
    }
}