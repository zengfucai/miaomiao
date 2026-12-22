package com.miaomiao.security;

import com.miaomiao.common.ForbiddenException;
import com.miaomiao.common.UnauthorizedException;
import com.miaomiao.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.Cookie;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 统一登录认证 + 权限校验拦截器。
 * 权限判断完全在后端完成，前端隐藏按钮仅用于体验优化。
 */
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final UserService userService;
    private final SessionTokenService sessionTokenService;
    private final SessionRegistryService sessionRegistryService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 放行 CORS 预检
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        // 公开接口
        boolean isPublic = handlerMethod.hasMethodAnnotation(PublicApi.class)
                || handlerMethod.getBeanType().isAnnotationPresent(PublicApi.class);
        if (isPublic) {
            return true;
        }

        HttpSession session = request.getSession(false);
        boolean adminPortal = request.getRequestURI().startsWith("/api/admin")
                || "admin".equalsIgnoreCase(request.getHeader("X-Portal"));
        Long userId = null;
        String sid = null;
        if (adminPortal) {
            String token = null;
            Cookie[] cookies = request.getCookies();
            if (cookies != null) {
                for (Cookie c : cookies) {
                    if (SessionTokenService.ADMIN_COOKIE.equals(c.getName())) token = c.getValue();
                }
            }
            userId = sessionTokenService.resolveAdmin(token);
            if (userId == null && token == null && session != null) {
                Object userIdObj = session.getAttribute("userId");
                if (userIdObj != null) {
                    userId = Long.valueOf(userIdObj.toString());
                    sid = session.getId();
                }
            } else if (userId != null) {
                sid = token;
            }
            if (userId == null) {
                throw new UnauthorizedException("请先登录管理员账号");
            }
            if (sessionRegistryService.isKicked(userId, sid)) {
                sessionTokenService.revokeAdmin(token);
                throw new UnauthorizedException("该设备已被下线，请重新登录");
            }
        } else {
            String mallToken = readCookie(request, SessionTokenService.MALL_COOKIE);
            Long tokenUserId = sessionTokenService.resolveMall(mallToken);
            if (tokenUserId != null) {
                userId = tokenUserId;
                sid = mallToken;
            } else if (mallToken == null) {
                Object userIdObj = session == null ? null : session.getAttribute("userId");
                if (userIdObj != null) {
                    userId = Long.valueOf(userIdObj.toString());
                    sid = session.getId();
                }
            }
            if (userId == null) {
                throw new UnauthorizedException("登录已失效，请重新登录");
            }
            if (sessionRegistryService.isKicked(userId, sid)) {
                if (mallToken != null) sessionTokenService.revokeMall(mallToken);
                if (session != null) session.invalidate();
                throw new UnauthorizedException("该设备已被下线，请重新登录");
            }
        }
        LoginUser loginUser = userService.buildLoginUser(userId);
        if (loginUser == null) {
            if (!adminPortal && session != null) session.invalidate();
            throw new UnauthorizedException("账号不存在或已被禁用");
        }
        if (adminPortal && !isPlatformUser(loginUser)) {
            throw new ForbiddenException("该账号没有平台后台权限");
        }
        AuthContext.set(loginUser);
        // 兼容旧会话：首次认证时补登记设备，便于后续设备管理
        sessionRegistryService.touchCurrent(request, userId, sid, adminPortal ? "ADMIN" : "MALL");

        RequirePermission required = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (required == null) {
            required = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (required != null && !loginUser.hasPermission(required.value())) {
            throw new ForbiddenException("无权访问该功能");
        }
        // 删除类后台操作（DELETE /api/admin/**）仅超级管理员可执行
        if ("DELETE".equalsIgnoreCase(request.getMethod())
                && request.getRequestURI().startsWith("/api/admin")
                && !loginUser.hasRole("SUPER_ADMIN")) {
            throw new ForbiddenException("删除数据仅超级管理员可执行");
        }
        return true;
    }

    private String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }

    private boolean isPlatformUser(LoginUser user) {
        if (user == null) return false;
        if (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN")
                || user.hasRole("OPERATOR") || user.hasRole("FINANCE")) {
            return true;
        }
        return user.getPermissions() != null
                && user.getPermissions().stream().anyMatch(p -> p != null && p.startsWith("admin:"));
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AuthContext.clear();
    }
}
