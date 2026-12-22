package com.miaomiao.user.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import com.miaomiao.security.PublicApi;
import com.miaomiao.security.SessionTokenService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseCookie;
import com.miaomiao.user.dto.LoginRequest;
import com.miaomiao.user.dto.RegisterRequest;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final SessionTokenService sessionTokenService;

    @PublicApi
    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(userService.register(req));
    }

    @PublicApi
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest req,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        LoginUser loginUser = userService.login(req);
        boolean adminPortal = "admin".equalsIgnoreCase(request.getHeader("X-Portal"))
                || req.getUsername() != null && loginUser.hasPermission("admin:user:manage");
        if (adminPortal) {
            // 管理后台使用独立 Cookie 令牌，不动前台/商家共享的 JSESSIONID
            String token = sessionTokenService.issueAdmin(loginUser.getUserId());
            ResponseCookie cookie = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, token)
                    .path("/").httpOnly(false).sameSite("Lax").maxAge(7 * 24 * 3600).build();
            response.addHeader("Set-Cookie", cookie.toString());
        } else {
            HttpSession session = request.getSession(true);
            // 防会话固定攻击：登录成功后更换 session id
            request.changeSessionId();
            session.setAttribute("userId", loginUser.getUserId());
        }
        Map<String, Object> vo = toVo(loginUser);
        vo.put("portal", adminPortal ? "admin" : "mall");
        return ApiResponse.ok(vo);
    }

    @PublicApi
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        boolean adminPortal = "admin".equalsIgnoreCase(request.getHeader("X-Portal"));
        if (adminPortal) {
            Cookie[] cookies = request.getCookies();
            if (cookies != null) {
                for (Cookie c : cookies) {
                    if (SessionTokenService.ADMIN_COOKIE.equals(c.getName())) {
                        sessionTokenService.revokeAdmin(c.getValue());
                    }
                }
            }
            ResponseCookie clear = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, "")
                    .path("/").httpOnly(false).sameSite("Lax").maxAge(0).build();
            response.addHeader("Set-Cookie", clear.toString());
        } else {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
        }
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<Map<String, Object>> me() {
        LoginUser loginUser = AuthContext.require();
        SysUser user = userService.getById(loginUser.getUserId());
        Map<String, Object> vo = toVo(loginUser);
        vo.put("nickname", user.getNickname());
        vo.put("phone", user.getPhone());
        vo.put("email", user.getEmail());
        vo.put("createdAt", user.getCreatedAt());
        return ApiResponse.ok(vo);
    }

    private Map<String, Object> toVo(LoginUser u) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("userId", u.getUserId());
        vo.put("username", u.getUsername());
        vo.put("nickname", u.getNickname());
        vo.put("status", u.getStatus());
        vo.put("roles", u.getRoleCodes());
        vo.put("permissions", u.getPermissions());
        return vo;
    }
}