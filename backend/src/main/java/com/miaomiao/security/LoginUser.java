package com.miaomiao.security;

import lombok.Data;

import java.util.HashSet;
import java.util.Set;

/**
 * 当前请求的登录用户上下文（由 AuthInterceptor 注入）。
 */
@Data
public class LoginUser {

    private Long userId;
    private String username;
    private String nickname;
    private String status;
    private Set<String> roleCodes = new HashSet<>();
    private Set<String> permissions = new HashSet<>();

    public boolean hasPermission(String permission) {
        return permissions != null && permissions.contains(permission);
    }

    public boolean hasRole(String roleCode) {
        return roleCodes != null && roleCodes.contains(roleCode);
    }
}