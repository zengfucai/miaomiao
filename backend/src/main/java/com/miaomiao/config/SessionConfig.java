package com.miaomiao.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

import java.time.Duration;

/**
 * 登录会话 Cookie 配置：登录态保存 30 天，关闭浏览器或后端重启后仍可保持登录。
 * 会话数据存储在 Redis（spring.session.store-type=redis），不随 Java 进程重启丢失。
 */
@Configuration
public class SessionConfig {

    @Bean
    public CookieSerializer cookieSerializer(
            @Value("${server.servlet.session.cookie.name:JSESSIONID}") String cookieName,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secure,
            @Value("${server.servlet.session.cookie.same-site:lax}") String sameSite,
            @Value("${server.servlet.session.cookie.max-age:30d}") Duration cookieMaxAge) {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName(cookieName);
        serializer.setCookiePath("/");
        // 读取 server.servlet.session.cookie.max-age（支持 SESSION_COOKIE_MAX_AGE 环境变量）
        serializer.setCookieMaxAge((int) cookieMaxAge.getSeconds());
        serializer.setUseHttpOnlyCookie(true);
        serializer.setUseSecureCookie(secure);
        serializer.setSameSite(sameSite);
        return serializer;
    }
}