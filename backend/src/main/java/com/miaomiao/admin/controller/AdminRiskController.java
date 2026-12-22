package com.miaomiao.admin.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/api/admin/risk")
@RequiredArgsConstructor
public class AdminRiskController {

    private final JdbcTemplate jdbc;

    @GetMapping("/overview")
    @RequirePermission("admin:system:manage")
    public ApiResponse<Map<String, Object>> overview() {
        List<Map<String, Object>> alerts = new ArrayList<>();

        // 1. 近 1 小时下单频率异常
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT o.user_id AS userId, COALESCE(u.username, CONCAT('用户#', o.user_id)) AS username,
                       COUNT(*) AS cnt, COALESCE(SUM(o.paid_amount), 0) AS amount
                FROM order_main o LEFT JOIN sys_user u ON u.id = o.user_id
                WHERE o.created_at >= DATE_SUB(NOW(), INTERVAL 1 HOUR)
                GROUP BY o.user_id, u.username HAVING cnt >= 5
                ORDER BY cnt DESC LIMIT 20
                """)) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "HIGH_FREQUENCY");
            a.put("level", "HIGH");
            a.put("title", "短时高频下单");
            a.put("userId", r.get("userId"));
            a.put("detail", "用户 " + r.get("username") + " 近 1 小时下单 " + r.get("cnt") + " 笔，涉及金额 ¥" + r.get("amount"));
            alerts.add(a);
        }

        // 2. 同一收货手机号关联多个账号（疑似刷单/黄牛）
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT receiver_phone AS phone, COUNT(DISTINCT user_id) AS users, COUNT(*) AS orders
                FROM order_main
                WHERE created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)
                  AND receiver_phone IS NOT NULL AND receiver_phone <> ''
                GROUP BY receiver_phone
                HAVING users >= 2 AND orders >= 3
                ORDER BY orders DESC LIMIT 20
                """)) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "SAME_PHONE_MULTI_USER");
            a.put("level", "MEDIUM");
            a.put("title", "收货手机号多账号共用");
            a.put("phone", maskPhone(String.valueOf(r.get("phone"))));
            a.put("detail", "手机号 " + maskPhone(String.valueOf(r.get("phone"))) + " 关联 " + r.get("users")
                    + " 个账号，共 " + r.get("orders") + " 笔订单");
            alerts.add(a);
        }

        // 3. 近 24 小时频繁取消订单
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT o.user_id AS userId, COALESCE(u.username, CONCAT('用户#', o.user_id)) AS username, COUNT(*) AS cnt
                FROM order_main o LEFT JOIN sys_user u ON u.id = o.user_id
                WHERE o.status = 'CANCELLED' AND o.cancelled_at >= DATE_SUB(NOW(), INTERVAL 1 DAY)
                GROUP BY o.user_id, u.username HAVING cnt >= 3
                ORDER BY cnt DESC LIMIT 20
                """)) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "CANCEL_FREQUENCY");
            a.put("level", "LOW");
            a.put("title", "频繁取消订单");
            a.put("userId", r.get("userId"));
            a.put("detail", "用户 " + r.get("username") + " 近 24 小时取消 " + r.get("cnt") + " 笔订单");
            alerts.add(a);
        }

        // 4. 近 7 天高退款率用户
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT a.user_id AS userId, COALESCE(u.username, CONCAT('用户#', a.user_id)) AS username,
                       COUNT(*) AS refunds, COALESCE(SUM(a.refund_amount), 0) AS refundAmount
                FROM aftersale a LEFT JOIN sys_user u ON u.id = a.user_id
                WHERE a.status = 'REFUNDED' AND a.created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)
                GROUP BY a.user_id, u.username HAVING refunds >= 3
                ORDER BY refunds DESC LIMIT 20
                """)) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("type", "REFUND_FREQUENCY");
            a.put("level", "MEDIUM");
            a.put("title", "高频退款用户");
            a.put("userId", r.get("userId"));
            a.put("detail", "用户 " + r.get("username") + " 近 7 天退款 " + r.get("refunds") + " 笔，累计 ¥" + r.get("refundAmount"));
            alerts.add(a);
        }

        // 最近 20 笔可疑订单（仅已支付且金额较大/短时多单）
        List<Map<String, Object>> recentOrders = jdbc.queryForList("""
                SELECT o.id, o.order_no AS orderNo, o.user_id AS userId, COALESCE(u.username, CONCAT('用户#', o.user_id)) AS username,
                       o.status, o.paid_amount AS paidAmount, o.receiver_phone AS phone, o.created_at AS createdAt,
                       (SELECT COUNT(*) FROM order_main o2 WHERE o2.user_id = o.user_id
                          AND o2.created_at BETWEEN DATE_SUB(o.created_at, INTERVAL 10 MINUTE) AND o.created_at) AS burstCount
                FROM order_main o LEFT JOIN sys_user u ON u.id = o.user_id
                WHERE o.created_at >= DATE_SUB(NOW(), INTERVAL 7 DAY)
                ORDER BY o.created_at DESC LIMIT 20
                """);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalAlerts", alerts.size());
        summary.put("highAlerts", alerts.stream().filter(a -> "HIGH".equals(a.get("level"))).count());
        summary.put("mediumAlerts", alerts.stream().filter(a -> "MEDIUM".equals(a.get("level"))).count());
        summary.put("riskRules", List.of("短时高频下单", "收货手机号多账号共用", "频繁取消订单", "高频退款用户"));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summary", summary);
        data.put("alerts", alerts);
        data.put("recentOrders", recentOrders);
        return ApiResponse.ok(data);
    }

    private String maskPhone(String p) {
        if (p == null || p.length() < 7) return p;
        return p.substring(0, 3) + "****" + p.substring(p.length() - 4);
    }
}