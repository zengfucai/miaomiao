package com.miaomiao.chat.ws;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final ChatWebSocketHandler chatWebSocketHandler;
    private final ChatHandshakeInterceptor chatHandshakeInterceptor;

    /** 允许的 Origin 模式，逗号分隔；通过环境变量 WS_ALLOWED_ORIGIN_PATTERNS 配置，默认 * */
    @Value("${miaomiao.ws.allowed-origin-patterns:*}")
    private String allowedOriginPatterns;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String[] patterns = java.util.Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
        // 同时暴露 /ws/chat（独立 WS 域名/路径）与 /api/ws/chat（复用现有 /api 反向代理）
        for (String path : new String[]{"/ws/chat", "/api/ws/chat"}) {
            registry.addHandler(chatWebSocketHandler, path)
                    .addInterceptors(chatHandshakeInterceptor)
                    .setAllowedOriginPatterns(patterns.length == 0 ? new String[]{"*"} : patterns);
        }
    }
}