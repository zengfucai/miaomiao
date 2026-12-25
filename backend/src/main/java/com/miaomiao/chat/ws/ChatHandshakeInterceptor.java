package com.miaomiao.chat.ws;

import com.miaomiao.security.LoginUser;
import com.miaomiao.security.SessionTokenService;
import com.miaomiao.user.service.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WebSocket 握手鉴权：复用登录 HttpSession 与商城/后台 Cookie 令牌，未登录直接拒绝握手。
 */
@Component
@RequiredArgsConstructor
public class ChatHandshakeInterceptor implements HandshakeInterceptor {

    private final UserService userService;
    private final SessionTokenService sessionTokenService;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            response.setStatusCode(org.springframework.http.HttpStatus.BAD_REQUEST);
            return false;
        }
        jakarta.servlet.http.HttpServletRequest req = servletRequest.getServletRequest();
        String portal = req.getParameter("portal");
        String referer = req.getHeader("Referer");
        boolean adminPortal = "admin".equalsIgnoreCase(portal) || (referer != null && referer.contains("/admin"));
        // Cookie 令牌登录（商城/后台均为令牌会话，未必有 HttpSession.userId）；与 HTTP 接口使用同一套令牌
        // 同一浏览器可能同时持有买家令牌和后台令牌，按门户选择身份；HttpSession 只作兜底，避免串号
        Long userId;
        if (adminPortal) {
            userId = sessionTokenService.resolveAdmin(readCookie(req, SessionTokenService.ADMIN_COOKIE));
            if (userId == null) {
                userId = sessionTokenService.resolveMall(readCookie(req, SessionTokenService.MALL_COOKIE));
            }
        } else {
            userId = sessionTokenService.resolveMall(readCookie(req, SessionTokenService.MALL_COOKIE));
            if (userId == null) {
                userId = sessionTokenService.resolveAdmin(readCookie(req, SessionTokenService.ADMIN_COOKIE));
            }
        }
        HttpSession session = req.getSession(false);
        if (userId == null) {
            Object userIdObj = session == null ? null : session.getAttribute("userId");
            if (userIdObj != null) {
                try { userId = Long.valueOf(userIdObj.toString()); } catch (Exception ignored) { userId = null; }
            }
        }
        if (userId == null) {
            response.setStatusCode(org.springframework.http.HttpStatus.UNAUTHORIZED);
            return false;
        }
        LoginUser user = userService.buildLoginUser(userId);
        if (user == null) {
            response.setStatusCode(org.springframework.http.HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put("userId", user.getUserId());
        attributes.put("nickname", user.getNickname() == null ? user.getUsername() : user.getNickname());
        return true;
    }

    private String readCookie(jakarta.servlet.http.HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // no-op
    }
}