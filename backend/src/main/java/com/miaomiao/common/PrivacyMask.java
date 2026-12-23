package com.miaomiao.common;

/**
 * 收货信息脱敏工具：只保留业务必要的信息，避免订单页把完整姓名、手机号、门牌号直接暴露。
 */
public final class PrivacyMask {

    private PrivacyMask() {
    }

    public static String name(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String v = value.trim();
        return v.charAt(0) + "**";
    }

    public static String phone(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String p = value.trim();
        if (p.length() <= 4) {
            return "****";
        }
        if (p.length() <= 7) {
            return p.substring(0, 2) + "****";
        }
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }

    public static String address(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return "详细地址已脱敏";
    }
}
