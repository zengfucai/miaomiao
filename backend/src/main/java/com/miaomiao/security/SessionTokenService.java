package com.miaomiao.security;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理后台独立登录令牌：与前台买家/商家使用的 HttpSession 隔离，
 * 同一浏览器同时登录管理员和买家/商家时不会互相覆盖。
 */
@Component
public class SessionTokenService {

    public static final String ADMIN_COOKIE = "MM_ADMIN_TOKEN";
    private final Map<String, Long> adminTokens = new ConcurrentHashMap<>();

    public String issueAdmin(Long userId) {
        String token = UUID.randomUUID().toString().replace("-", "");
        adminTokens.put(token, userId);
        return token;
    }

    public Long resolveAdmin(String token) {
        return token == null ? null : adminTokens.get(token);
    }

    public void revokeAdmin(String token) {
        if (token != null) adminTokens.remove(token);
    }
}