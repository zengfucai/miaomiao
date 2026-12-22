package com.miaomiao.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.HttpSessionIdResolver;

import java.time.Duration;

/**
 * 登录会话 Cookie 配置：登录态保存 30 天，关闭浏览器或后端重启后仍可保持登录。
 * 会话数据存储在 Redis（spring.session.store-type=redis），不随 Java 进程重启丢失。
 */
@Configuration
public class SessionConfig {

    @Bean
    public HttpSessionIdResolver httpSessionIdResolver(CookieSerializer cookieSerializer) {
        CookieHttpSessionIdResolver resolver = new CookieHttpSessionIdResolver();
        resolver.setCookieSerializer(cookieSerializer);
        return resolver;
    }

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
        // 未勾选「保持登录」时，登录请求会把 mm.remember=false 写入 request，
        // 这里把会话 Cookie 降级为浏览器会话级（关闭浏览器即失效）。
        return new CookieSerializer() {
            @Override
            public void writeCookieValue(CookieValue cookieValue) {
                Object remember = cookieValue.getRequest() == null ? null
                        : cookieValue.getRequest().getAttribute("mm.remember");
                if (remember == null) {
                    // Spring Session 某些路径下 CookieValue.request 为空，回退到当前请求上下文
                    var attrs = RequestContextHolder.getRequestAttributes();
                    if (attrs instanceof ServletRequestAttributes sra) {
                        remember = sra.getRequest().getAttribute("mm.remember");
                    }
                }
                if ("false".equals(String.valueOf(remember))) {
                    cookieValue.setCookieMaxAge(-1);
                }
                serializer.writeCookieValue(cookieValue);
            }

            @Override
            public java.util.List<String> readCookieValues(jakarta.servlet.http.HttpServletRequest request) {
                return serializer.readCookieValues(request);
            }
        };
    }
}