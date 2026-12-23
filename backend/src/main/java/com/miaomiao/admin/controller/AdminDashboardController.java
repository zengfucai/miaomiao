package com.miaomiao.admin.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

@RestController
@RequestMapping("/api/admin/dashboard")
@RequiredArgsConstructor
public class AdminDashboardController {

    private final JdbcTemplate jdbc;

    @GetMapping
    @RequirePermission("admin:overview:view")
    public ApiResponse<Map<String, Object>> dashboard() {
        Map<String, Object> result = new LinkedHashMap<>();
        String paidStatuses = "('PAID','SHIPPED','COMPLETED','REFUNDED')";

        // 看板统一按商品成交额口径：只统计订单项商品金额（扣除优惠券与退款），不含运费
        Map<String, Object> total = jdbc.queryForMap("""
                SELECT COUNT(DISTINCT o.id) AS orderCount,
                       COALESCE(SUM(x.gross),0) AS paidAmount,
                       COALESCE(SUM(x.refunded),0) AS refundedAmount,
                       COALESCE(SUM(x.gross - x.refunded),0) AS netSales
                FROM order_main o
                JOIN (
                    SELECT order_id, SUM(total_amount - COALESCE(coupon_amount,0)) AS gross,
                           SUM(COALESCE(refunded_amount,0)) AS refunded
                    FROM order_item GROUP BY order_id
                ) x ON x.order_id = o.id
                WHERE o.paid_at IS NOT NULL AND o.status IN %s
                """.formatted(paidStatuses));
        Map<String, Object> today = jdbc.queryForMap("""
                SELECT COUNT(DISTINCT o.id) AS orderCount,
                       COALESCE(SUM(x.gross - x.refunded),0) AS netSales
                FROM order_main o
                JOIN (
                    SELECT order_id, SUM(total_amount - COALESCE(coupon_amount,0)) AS gross,
                           SUM(COALESCE(refunded_amount,0)) AS refunded
                    FROM order_item GROUP BY order_id
                ) x ON x.order_id = o.id
                WHERE o.paid_at >= CURDATE() AND o.paid_at < DATE_ADD(CURDATE(), INTERVAL 1 DAY)
                  AND o.status IN %s
                """.formatted(paidStatuses));
        int orderCount = ((Number) total.get("orderCount")).intValue();
        BigDecimal netSales = dec(total.get("netSales"));
        BigDecimal refunded = dec(total.get("refundedAmount"));
        BigDecimal paid = dec(total.get("paidAmount"));

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("netSales", netSales);
        overview.put("todaySales", dec(today.get("netSales")));
        overview.put("paidAmount", paid);
        overview.put("refundedAmount", refunded);
        overview.put("orderCount", orderCount);
        overview.put("todayOrders", ((Number) today.get("orderCount")).intValue());
        overview.put("avgOrderValue", orderCount == 0 ? BigDecimal.ZERO : netSales.divide(BigDecimal.valueOf(orderCount), 2, RoundingMode.HALF_UP));
        overview.put("refundRate", paid.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO
                : refunded.multiply(BigDecimal.valueOf(100)).divide(paid, 2, RoundingMode.HALF_UP));
        overview.put("newUsersToday", count("SELECT COUNT(*) FROM sys_user WHERE created_at >= CURDATE() AND created_at < DATE_ADD(CURDATE(), INTERVAL 1 DAY)"));
        overview.put("newUsers7d", count("SELECT COUNT(*) FROM sys_user WHERE created_at >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)"));
        overview.put("pendingAftersales", count("SELECT COUNT(*) FROM aftersale WHERE status IN ('PENDING','PLATFORM')"));
        overview.put("onSaleProducts", count("SELECT COUNT(*) FROM product_spu WHERE status = 'ON_SALE'"));
        // 统一财务口径：GMV 一律为净商品成交额（不含运费、已扣商品退款）；grossGmv 保留累计支付口径
        overview.put("grossGmv", paid);
        overview.put("totalGmv", netSales);
        overview.put("netGmv", netSales);
        overview.put("todayGmv", dec(jdbc.queryForObject("""
                SELECT COALESCE(SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)),0)
                FROM order_item oi JOIN order_main o ON o.id = oi.order_id
                WHERE o.paid_at >= CURDATE() AND o.paid_at < DATE_ADD(CURDATE(), INTERVAL 1 DAY)
                  AND o.status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
                """, BigDecimal.class)));
        overview.put("totalCommission", dec(jdbc.queryForObject("""
                SELECT COALESCE(SUM(commission_amount - refunded_commission_amount),0) FROM order_commission
                """, BigDecimal.class)));
        result.put("overview", overview);

        // 近 14 天成交趋势（补齐无成交日期）
        Map<LocalDate, Map<String, Object>> trendMap = new HashMap<>();
        List<Map<String, Object>> rawTrend = jdbc.queryForList("""
                SELECT DATE(o.paid_at) AS d, COUNT(DISTINCT o.id) AS orders,
                       COALESCE(SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)),0) AS sales
                FROM order_main o JOIN order_item oi ON oi.order_id = o.id
                WHERE o.paid_at >= DATE_SUB(CURDATE(), INTERVAL 13 DAY) AND o.status IN %s
                GROUP BY DATE(o.paid_at)
                """.formatted(paidStatuses));
        for (Map<String, Object> r : rawTrend) trendMap.put(toLocalDate(r.get("d")), r);
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 13; i >= 0; i--) {
            LocalDate day = LocalDate.now().minusDays(i);
            Map<String, Object> r = trendMap.get(day);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", day.toString());
            row.put("sales", r == null ? BigDecimal.ZERO : dec(r.get("sales")));
            row.put("orders", r == null ? 0 : ((Number) r.get("orders")).intValue());
            trend.add(row);
        }
        result.put("trend", trend);

        result.put("shopRanking", jdbc.queryForList("""
                SELECT oi.shop_id AS shopId, MAX(s.shop_name) AS shopName,
                       SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)) AS sales,
                       SUM(oi.quantity - COALESCE(oi.refunded_quantity,0)) AS quantity
                FROM order_item oi
                JOIN order_main o ON o.id = oi.order_id
                LEFT JOIN shop s ON s.id = oi.shop_id
                WHERE o.paid_at IS NOT NULL AND o.status IN %s
                  AND s.status = 'OPEN'
                  AND s.shop_name NOT LIKE '%%测试%%' AND s.shop_name NOT LIKE '%%阶段%%'
                  AND s.shop_name NOT LIKE '%%冒烟%%' AND s.shop_name NOT LIKE '%%验收%%' AND s.shop_name NOT LIKE '%%喵测%%'
                GROUP BY oi.shop_id
                HAVING SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)) > 0
                ORDER BY sales DESC LIMIT 8
                """.formatted(paidStatuses)));

        result.put("productRanking", jdbc.queryForList("""
                SELECT oi.spu_id AS spuId, MAX(p.name) AS spuName,
                       SUM(oi.quantity - COALESCE(oi.refunded_quantity,0)) AS quantity,
                       SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)) AS sales
                FROM order_item oi
                JOIN order_main o ON o.id = oi.order_id
                JOIN shop s ON s.id = oi.shop_id
                JOIN product_spu p ON p.id = oi.spu_id AND p.status = 'ON_SALE'
                WHERE o.paid_at IS NOT NULL AND o.status IN %s
                  AND s.status = 'OPEN'
                  AND s.shop_name NOT LIKE '%%测试%%' AND s.shop_name NOT LIKE '%%阶段%%'
                  AND s.shop_name NOT LIKE '%%冒烟%%' AND s.shop_name NOT LIKE '%%验收%%' AND s.shop_name NOT LIKE '%%喵测%%'
                  AND p.name NOT LIKE '%%测试%%' AND p.name NOT LIKE '%%E2E%%'
                  AND p.name NOT LIKE '%%验收%%' AND p.name NOT LIKE '%%冒烟%%' AND p.name NOT LIKE '%%喵测%%'
                GROUP BY oi.spu_id
                HAVING SUM(oi.quantity - COALESCE(oi.refunded_quantity,0)) > 0
                ORDER BY sales DESC LIMIT 8
                """.formatted(paidStatuses)));

        return ApiResponse.ok(result);
    }

    @GetMapping("/finance-export")
    @RequirePermission("admin:finance:manage")
    public ResponseEntity<byte[]> financeExport(@RequestParam(required = false) String month) {
        YearMonth ym;
        try {
            ym = (month == null || month.isBlank()) ? YearMonth.now() : YearMonth.parse(month);
        } catch (Exception e) {
            ym = YearMonth.now();
        }
        String start = ym.atDay(1) + " 00:00:00";
        String end = ym.plusMonths(1).atDay(1) + " 00:00:00";
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT order_no, user_id, status, payment_method, paid_amount, refunded_amount,
                       (paid_amount - refunded_amount) AS net_amount, paid_at
                FROM order_main
                WHERE paid_at >= ? AND paid_at < ? AND paid_at IS NOT NULL
                ORDER BY paid_at DESC
                """, start, end);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("订单号,用户ID,订单状态,支付方式,实付金额,退款金额,净收入,支付时间\r\n");
        for (Map<String, Object> r : rows) {
            sb.append(csv(r.get("order_no"))).append(',')
                    .append(csv(r.get("user_id"))).append(',')
                    .append(csv(r.get("status"))).append(',')
                    .append(csv(r.get("payment_method"))).append(',')
                    .append(csv(r.get("paid_amount"))).append(',')
                    .append(csv(r.get("refunded_amount"))).append(',')
                    .append(csv(r.get("net_amount"))).append(',')
                    .append(csv(r.get("paid_at"))).append("\r\n");
        }
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        String filename = "miaomiao-reconciliation-" + ym + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(bytes);
    }

    private int count(String sql) {
        Integer n = jdbc.queryForObject(sql, Integer.class);
        return n == null ? 0 : n;
    }

    private BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal b) return b;
        return new BigDecimal(o.toString());
    }

    private LocalDate toLocalDate(Object o) {
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime().toLocalDate();
        return LocalDate.parse(o.toString().substring(0, 10));
    }

    private String csv(Object o) {
        if (o == null) return "";
        String s = o.toString().replace("\"", "\"\"");
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) return "\"" + s + "\"";
        return s;
    }
}