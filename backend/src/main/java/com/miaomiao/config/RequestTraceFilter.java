package com.miaomiao.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 统一请求追踪与访问日志：
 * 1. 优先沿用网关/客户端传入的 X-Request-Id，否则生成新 ID；
 * 2. 写入响应头与 MDC，日志格式中输出 [requestId]；
 * 3. 记录方法、路径、状态码、耗时，便于线上排障与监控。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    private static final String HEADER = "X-Request-Id";
    private static final String MDC_KEY = "requestId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String requestId = (incoming != null && !incoming.isBlank() && incoming.length() <= 64)
                ? incoming.trim()
                : UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        long start = System.currentTimeMillis();
        try {
            chain.doFilter(request, response);
        } finally {
            long cost = System.currentTimeMillis() - start;
            String uri = request.getRequestURI();
            if (response.getStatus() >= 500) {
                log.error("{} {} -> {} ({}ms)", request.getMethod(), uri, response.getStatus(), cost);
            } else if (!uri.startsWith("/actuator/")) {
                log.info("{} {} -> {} ({}ms)", request.getMethod(), uri, response.getStatus(), cost);
            }
            MDC.remove(MDC_KEY);
        }
    }
}