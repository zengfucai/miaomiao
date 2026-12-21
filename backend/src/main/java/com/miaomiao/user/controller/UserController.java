package com.miaomiao.user.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.user.dto.PasswordChangeRequest;
import com.miaomiao.user.dto.ProfileRequest;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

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
}