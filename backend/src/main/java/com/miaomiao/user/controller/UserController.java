package com.miaomiao.user.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.SessionRegistryService;
import com.miaomiao.security.SessionTokenService;
import com.miaomiao.user.dto.PasswordChangeRequest;
import com.miaomiao.user.dto.ProfileRequest;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final SessionRegistryService sessionRegistryService;
    private final SessionTokenService sessionTokenService;

    @GetMapping("/profile")
    public ApiResponse<SysUser> profile() {
        return ApiResponse.ok(userService.getById(AuthContext.currentUserId()));
    }

    @PutMapping("/profile")
    public ApiResponse<SysUser> updateProfile(@Valid @RequestBody ProfileRequest req) {
        return ApiResponse.ok(userService.updateProfile(AuthContext.currentUserId(), req));
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody PasswordChangeRequest req) {
        userService.changePassword(AuthContext.currentUserId(), req);
        return ApiResponse.ok();
    }

    @PostMapping("/cancel")
    public ApiResponse<Void> cancelAccount(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        Long userId = AuthContext.currentUserId();
        String password = body == null || body.get("password") == null ? null : body.get("password").toString();
        userService.cancelAccount(userId, password);
        sessionRegistryService.kickAllExcept(userId, "");
        sessionTokenService.revokeUserTokens(userId);
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
        return ApiResponse.ok();
    }

    @GetMapping("/notification-settings")
    public ApiResponse<Map<String, Object>> notificationSettings() {
        return ApiResponse.ok(userService.notificationSettings(AuthContext.currentUserId()));
    }

    @PutMapping("/notification-settings")
    public ApiResponse<Map<String, Object>> saveNotificationSettings(@RequestBody Map<String, Object> body) {
        Long userId = AuthContext.currentUserId();
        userService.saveNotificationSettings(userId, body);
        return ApiResponse.ok(userService.notificationSettings(userId));
    }
}