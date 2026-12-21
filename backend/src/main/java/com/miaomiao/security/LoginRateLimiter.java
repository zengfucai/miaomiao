package com.miaomiao.security;

import com.miaomiao.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 基于 Redis 的登录失败限流：10 分钟内连续失败 5 次，锁定该用户名 15 分钟。
 * Redis 不可用时自动降级（记录警告并放行），不影响正常登录。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginRateLimiter {

    private static final int MAX_FAIL = 5;
    private static final Duration FAIL_WINDOW = Duration.ofMinutes(10);
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final StringRedisTemplate redis;

    private String failKey(String username) {
        return "mm:login:fail:" + username.toLowerCase();
    }

    private String lockKey(String username) {
        return "mm:login:lock:" + username.toLowerCase();
    }

    public void checkNotLocked(String username) {
        try {
            Long ttl = redis.getExpire(lockKey(username));
            if (ttl != null && ttl > 0) {
                long minutes = Math.max(1, (ttl + 59) / 60);
                throw new BusinessException("登录失败次数过多，请在 " + minutes + " 分钟后重试");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            degrade(e);
        }
    }

    public void recordFailure(String username) {
        try {
            String key = failKey(username);
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, FAIL_WINDOW);
            }
            if (count != null && count >= MAX_FAIL) {
                redis.opsForValue().set(lockKey(username), "1", LOCK_DURATION);
                redis.delete(key);
            }
        } catch (Exception e) {
            degrade(e);
        }
    }

    public void clear(String username) {
        try {
            redis.delete(List.of(failKey(username), lockKey(username)));
        } catch (Exception e) {
            degrade(e);
        }
    }

    private void degrade(Exception e) {
        log.warn("Redis 不可用，登录限流已降级：{}", e.getMessage());
    }
}