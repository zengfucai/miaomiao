package com.miaomiao.user.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.WebUtils;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import com.miaomiao.security.PublicApi;
import com.miaomiao.security.SessionRegistryService;
import com.miaomiao.security.SessionTokenService;
import com.miaomiao.user.dto.LoginRequest;
import com.miaomiao.user.dto.RegisterRequest;
import com.miaomiao.user.entity.SysLoginLog;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.service.UserService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final SessionTokenService sessionTokenService;
    private final SessionRegistryService sessionRegistryService;
    private final StringRedisTemplate redis;

    @PublicApi
    @GetMapping("/captcha")
    public ApiResponse<Map<String, Object>> captcha() {
        int a = (int) (Math.random() * 9) + 1;
        int b = (int) (Math.random() * 9) + 1;
        String id = UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set("mm:captcha:" + id, String.valueOf(a + b), Duration.ofMinutes(5));
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("captchaId", id);
        vo.put("question", a + " + " + b + " = ?");
        return ApiResponse.ok(vo);
    }

    @PublicApi
    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req) {
        if (!Boolean.TRUE.equals(req.getAgreed())) {
            throw new BusinessException("请先阅读并同意用户注册协议与隐私政策");
        }
        if (req.getCaptchaId() == null || req.getCaptchaId().isBlank() || req.getCaptchaAnswer() == null) {
            throw new BusinessException("请填写验证码");
        }
        String key = "mm:captcha:" + req.getCaptchaId();
        String answer = redis.opsForValue().get(key);
        if (answer == null) {
            throw new BusinessException("验证码已过期，请刷新后重试");
        }
        if (!answer.equals(req.getCaptchaAnswer().trim())) {
            throw new BusinessException("验证码不正确");
        }
        redis.delete(key);
        return ApiResponse.ok(userService.register(req));
    }

    @PublicApi
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest req,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        LoginUser loginUser = userService.login(req);
        // 保持登录默认不勾选：只有明确传 true 才签发 30 天会话
        boolean remember = Boolean.TRUE.equals(req.getRememberMe());
        request.setAttribute("mm.remember", String.valueOf(remember));
        boolean adminPortal = "admin".equalsIgnoreCase(request.getHeader("X-Portal"));
        HttpSession session = request.getSession(false);
        String sid;
        String type = adminPortal ? "ADMIN" : "MALL";
        if (adminPortal) {
            // 管理后台使用独立 Cookie 令牌；同时写入同一个 HttpSession，
            // 保证「后台登录后前台也是同一账号」，不再出现前后台两套身份。
            String token = sessionTokenService.issueAdmin(loginUser.getUserId(), remember);
            ResponseCookie cookie = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, token)
                    .path("/").httpOnly(true).sameSite("Lax")
                    .maxAge(remember ? Duration.ofDays(30) : Duration.ofSeconds(-1)).build();
            response.addHeader("Set-Cookie", cookie.toString());
            HttpSession mallSession = request.getSession(true);
            request.changeSessionId();
            mallSession.setAttribute("userId", loginUser.getUserId());
            mallSession.setMaxInactiveInterval(remember ? 30 * 24 * 3600 : 2 * 3600);
            sid = token;
        } else {
            session = request.getSession(true);
            // 防会话固定攻击：登录成功后更换 session id
            request.changeSessionId();
            session.setAttribute("userId", loginUser.getUserId());
            session.setMaxInactiveInterval(remember ? 30 * 24 * 3600 : 2 * 3600);
            sid = session.getId();
        }
        sessionRegistryService.register(loginUser.getUserId(), sid, type, remember,
                WebUtils.currentIp(), request.getHeader("User-Agent"));
        Map<String, Object> vo = toVo(loginUser);
        vo.put("portal", adminPortal ? "admin" : "mall");
        vo.put("rememberMe", remember);
        return ApiResponse.ok(vo);
    }

    /**
     * 已在前台/商家登录的运营、财务、管理员直接进入后台，不再重复输入账号密码。
     * 只会给确实拥有后台权限的账号签发管理端令牌。
     */
    @PostMapping("/admin-elevate")
    public ApiResponse<Map<String, Object>> adminElevate(HttpServletRequest request, HttpServletResponse response) {
        LoginUser loginUser = AuthContext.require();
        boolean allowed = loginUser.getPermissions().stream().anyMatch(p -> p != null && p.startsWith("admin:"));
        if (!allowed && !loginUser.hasRole("SUPER_ADMIN") && !loginUser.hasRole("ADMIN")
                && !loginUser.hasRole("OPERATOR") && !loginUser.hasRole("FINANCE")) {
            throw new BusinessException(403, "该账号没有平台后台权限");
        }
        String token = sessionTokenService.issueAdmin(loginUser.getUserId(), false);
        ResponseCookie cookie = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, token)
                .path("/").httpOnly(true).sameSite("Lax").maxAge(Duration.ofSeconds(-1)).build();
        response.addHeader("Set-Cookie", cookie.toString());
        sessionRegistryService.register(loginUser.getUserId(), token, "ADMIN", false,
                WebUtils.currentIp(), request.getHeader("User-Agent"));
        Map<String, Object> vo = toVo(loginUser);
        vo.put("portal", "admin");
        return ApiResponse.ok(vo);
    }

    @PublicApi
    @PostMapping("/forgot-password")
    public ApiResponse<Void> forgotPassword(@RequestBody Map<String, Object> body) {
        userService.forgotPassword(
                body == null || body.get("username") == null ? null : body.get("username").toString(),
                body == null || body.get("phone") == null ? null : body.get("phone").toString(),
                body == null || body.get("newPassword") == null ? null : body.get("newPassword").toString());
        return ApiResponse.ok();
    }

    @PublicApi
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        boolean adminPortal = "admin".equalsIgnoreCase(request.getHeader("X-Portal"));
        if (adminPortal) {
            String token = readAdminToken(request);
            if (token != null) {
                Long userId = sessionTokenService.resolveAdmin(token);
                if (userId != null) sessionRegistryService.kick(userId, token);
                sessionTokenService.revokeAdmin(token);
            }
            ResponseCookie clear = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, "")
                    .path("/").httpOnly(true).sameSite("Lax").maxAge(0).build();
            response.addHeader("Set-Cookie", clear.toString());
            // 统一会话：后台退出同时结束前台/商家会话，避免「后台退出、前台仍是超管」
            HttpSession mallSession = request.getSession(false);
            if (mallSession != null) {
                mallSession.invalidate();
            }
            ResponseCookie clearMall = ResponseCookie.from("JSESSIONID", "")
                    .path("/").httpOnly(true).sameSite("Lax").maxAge(0).build();
            response.addHeader("Set-Cookie", clearMall.toString());
        } else {
            HttpSession session = request.getSession(false);
            if (session != null) {
                Object uid = session.getAttribute("userId");
                if (uid != null) sessionRegistryService.kick(Long.valueOf(uid.toString()), session.getId());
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
        vo.put("phoneMasked", maskPhone(user.getPhone()));
        vo.put("email", user.getEmail());
        vo.put("createdAt", user.getCreatedAt());
        return ApiResponse.ok(vo);
    }

    @GetMapping("/sessions")
    public ApiResponse<List<Map<String, Object>>> sessions(HttpServletRequest request) {
        Long userId = AuthContext.currentUserId();
        return ApiResponse.ok(sessionRegistryService.list(userId, currentSid(request)));
    }

    @DeleteMapping("/sessions/{sid}")
    public ApiResponse<Void> kickSession(@PathVariable String sid,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        Long userId = AuthContext.currentUserId();
        sessionRegistryService.kick(userId, sid);
        sessionTokenService.revokeAdmin(sid);
        if (currentSid(request).equals(sid)) {
            HttpSession session = request.getSession(false);
            if (session != null) session.invalidate();
            ResponseCookie clear = ResponseCookie.from(SessionTokenService.ADMIN_COOKIE, "")
                    .path("/").httpOnly(true).sameSite("Lax").maxAge(0).build();
            response.addHeader("Set-Cookie", clear.toString());
        }
        return ApiResponse.ok();
    }

    @PostMapping("/sessions/kick-others")
    public ApiResponse<Void> kickOthers(HttpServletRequest request) {
        Long userId = AuthContext.currentUserId();
        sessionRegistryService.kickAllExcept(userId, currentSid(request));
        return ApiResponse.ok();
    }

    @GetMapping("/login-records")
    public ApiResponse<List<SysLoginLog>> loginRecords() {
        return ApiResponse.ok(userService.loginLogsByUser(AuthContext.currentUserId()));
    }

    private String readAdminToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if (SessionTokenService.ADMIN_COOKIE.equals(c.getName())) return c.getValue();
            }
        }
        return null;
    }

    private String currentSid(HttpServletRequest request) {
        boolean adminPortal = "admin".equalsIgnoreCase(request.getHeader("X-Portal"))
                || request.getRequestURI().startsWith("/api/admin");
        if (adminPortal) {
            String token = readAdminToken(request);
            return token == null ? "" : token;
        }
        HttpSession session = request.getSession(false);
        return session == null ? "" : session.getId();
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return phone == null ? "" : phone;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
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