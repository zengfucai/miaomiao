package com.miaomiao.user.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import com.miaomiao.security.PublicApi;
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

    @PublicApi
    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req) {
        return ApiResponse.ok(userService.register(req));
    }

    @PublicApi
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@Valid @RequestBody LoginRequest req,
                                                  HttpServletRequest request) {
        LoginUser loginUser = userService.login(req);
        HttpSession session = request.getSession(true);
        // 防会话固定攻击：登录成功后更换 session id
        request.changeSessionId();
        session.setAttribute("userId", loginUser.getUserId());
        return ApiResponse.ok(toVo(loginUser));
    }

    @PublicApi
    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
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