package com.miaomiao.security;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/**
 * 前后台独立登录令牌。令牌落 Redis，服务重启/多实例不会掉线；
 * 同时按用户维护索引，改密/重置密码时可一次撤销全部旧令牌。
 */
@Component
@RequiredArgsConstructor
public class SessionTokenService {

    public static final String ADMIN_COOKIE = "MM_ADMIN_TOKEN";
    public static final String MALL_COOKIE = "MM_MALL_TOKEN";
    private static final Duration SHORT_TTL = Duration.ofHours(2);
    private static final String ADMIN_KEY = "mm:token:admin:";
    private static final String MALL_KEY = "mm:token:mall:";
    private static final String USER_INDEX = "mm:token:user:";

    private final StringRedisTemplate redis;

    public String issueAdmin(Long userId, boolean remember) {
        return issueAdmin(userId, remember, 30);
    }

    public String issueAdmin(Long userId, boolean remember, int rememberDays) {
        int days = Math.max(1, Math.min(rememberDays <= 0 ? 30 : rememberDays, 365));
        return issue("ADMIN", userId, remember ? Duration.ofDays(days) : SHORT_TTL);
    }

    public String issueMall(Long userId, int rememberDays) {
        int days = Math.max(1, Math.min(rememberDays <= 0 ? 30 : rememberDays, 365));
        return issue("MALL", userId, Duration.ofDays(days));
    }

    private String issue(String type, Long userId, Duration ttl) {
        String token = UUID.randomUUID().toString().replace("-", "");
        String key = key(type, token);
        redis.opsForValue().set(key, String.valueOf(userId), ttl);
        String idx = USER_INDEX + userId;
        redis.opsForSet().add(idx, type + ":" + hash(token));
        redis.expire(idx, ttl.plusDays(1));
        return token;
    }

    public Long resolveAdmin(String token) {
        return resolve("ADMIN", token);
    }

    public Long resolveMall(String token) {
        return resolve("MALL", token);
    }

    private Long resolve(String type, String token) {
        if (token == null || token.isBlank()) return null;
        String v = redis.opsForValue().get(key(type, token));
        if (v == null) return null;
        try {
            return Long.valueOf(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void revokeAdmin(String token) {
        revoke("ADMIN", token);
    }

    public void revokeMall(String token) {
        revoke("MALL", token);
    }

    private void revoke(String type, String token) {
        if (token == null) return;
        redis.delete(key(type, token));
    }

    /** 改密/重置/找回密码后撤销该用户全部旧令牌，旧设备必须重新登录 */
    public void revokeUserTokens(Long userId) {
        if (userId == null) return;
        String idx = USER_INDEX + userId;
        Set<String> members = redis.opsForSet().members(idx);
        if (members != null) {
            for (String m : members) {
                int p = m.indexOf(':');
                if (p > 0) {
                    String type = m.substring(0, p);
                    redis.delete(("ADMIN".equals(type) ? ADMIN_KEY : MALL_KEY) + m.substring(p + 1));
                }
            }
        }
        redis.delete(idx);
    }

    private String key(String type, String token) {
        return ("ADMIN".equals(type) ? ADMIN_KEY : MALL_KEY) + hash(token);
    }

    /** 令牌只以 SHA-256 摘要落 Redis，数据库/设备列表都不出现可直接冒用的原始 token */
    public static String hash(String token) {
        if (token == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("token hash failed", e);
        }
    }
}
