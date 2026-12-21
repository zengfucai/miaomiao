package com.miaomiao.security;

import com.miaomiao.common.UnauthorizedException;

/**
 * 线程级登录用户上下文。
 */
public final class AuthContext {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private AuthContext() {
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        return HOLDER.get();
    }

    public static LoginUser require() {
        LoginUser user = HOLDER.get();
        if (user == null) {
            throw new UnauthorizedException("请先登录");
        }
        return user;
    }

    public static Long currentUserId() {
        return require().getUserId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}