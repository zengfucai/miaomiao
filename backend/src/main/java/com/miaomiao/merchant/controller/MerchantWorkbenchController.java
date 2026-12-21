package com.miaomiao.merchant.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.service.ShopService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/merchant/workbench")
@RequiredArgsConstructor
public class MerchantWorkbenchController {

    private final ShopService shopService;
    private final JdbcTemplate jdbc;

    @GetMapping
    public ApiResponse<Map<String, Object>> workbench() {
        Long userId = AuthContext.currentUserId();
        List<Map<String, Object>> myShops = shopService.listMyShops(userId);
        List<Long> shopIds = myShops.stream()
                .map(s -> ((Number) s.get("id")).longValue())
                .toList();

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("todaySales", BigDecimal.ZERO);
        totals.put("monthSales", BigDecimal.ZERO);
        totals.put("totalSales", BigDecimal.ZERO);
        totals.put("pendingShip", 0);
        totals.put("pendingAftersale", 0);
        totals.put("onSaleProducts", 0);

        List<Map<String, Object>> shops = new ArrayList<>();
        if (!shopIds.isEmpty()) {
            String in = placeholders(shopIds);

            // 各店铺销售统计
            Map<Long, Map<String, Object>> salesByShop = new HashMap<>();
            for (Map<String, Object> r : jdbc.queryForList("""
                    SELECT s.shop_id AS shopId,
                           COALESCE(SUM(CASE WHEN DATE(o.paid_at) = CURDATE() THEN s.payable_amount - COALESCE(s.refunded_amount,0) ELSE 0 END),0) AS todaySales,
                           COALESCE(SUM(CASE WHEN DATE_FORMAT(o.paid_at, '%%Y-%%m') = DATE_FORMAT(CURDATE(), '%%Y-%%m') THEN s.payable_amount - COALESCE(s.refunded_amount,0) ELSE 0 END),0) AS monthSales,
                           COALESCE(SUM(s.payable_amount - COALESCE(s.refunded_amount,0)),0) AS totalSales
                    FROM order_sub s JOIN order_main o ON o.id = s.order_id
                    WHERE s.shop_id IN (%s) AND o.paid_at IS NOT NULL
                      AND o.status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
                    GROUP BY s.shop_id
                    """.formatted(in), shopIds.toArray())) {
                salesByShop.put(((Number) r.get("shopId")).longValue(), r);
            }

            Map<Long, Integer> pendingShip = countMap("""
                    SELECT shop_id AS shopId, COUNT(*) AS cnt FROM order_sub
                    WHERE shop_id IN (%s) AND status = 'PAID' GROUP BY shop_id
                    """.formatted(in), shopIds);

            Map<Long, Integer> pendingAfter = countMap("""
                    SELECT shop_id AS shopId, COUNT(*) AS cnt FROM aftersale
                    WHERE shop_id IN (%s) AND status IN ('PENDING','WAIT_RETURN','WAIT_RECEIVE','PLATFORM','RETURN_SHIPPED')
                    GROUP BY shop_id
                    """.formatted(in), shopIds);

            Map<Long, Integer> productCount = countMap("""
                    SELECT shop_id AS shopId, COUNT(*) AS cnt FROM product_spu
                    WHERE shop_id IN (%s) AND status = 'ON_SALE' GROUP BY shop_id
                    """.formatted(in), shopIds);

            for (Map<String, Object> shop : myShops) {
                Long id = ((Number) shop.get("id")).longValue();
                Map<String, Object> sales = salesByShop.getOrDefault(id, Map.of());
                BigDecimal today = dec(sales.get("todaySales"));
                BigDecimal month = dec(sales.get("monthSales"));
                BigDecimal total = dec(sales.get("totalSales"));
                int ship = pendingShip.getOrDefault(id, 0);
                int after = pendingAfter.getOrDefault(id, 0);
                int prod = productCount.getOrDefault(id, 0);
                Map<String, Object> item = new LinkedHashMap<>(shop);
                item.put("todaySales", today);
                item.put("monthSales", month);
                item.put("totalSales", total);
                item.put("pendingShip", ship);
                item.put("pendingAftersale", after);
                item.put("onSaleProducts", prod);
                shops.add(item);

                totals.put("todaySales", dec(totals.get("todaySales")).add(today));
                totals.put("monthSales", dec(totals.get("monthSales")).add(month));
                totals.put("totalSales", dec(totals.get("totalSales")).add(total));
                totals.put("pendingShip", (Integer) totals.get("pendingShip") + ship);
                totals.put("pendingAftersale", (Integer) totals.get("pendingAftersale") + after);
                totals.put("onSaleProducts", (Integer) totals.get("onSaleProducts") + prod);
            }
        }

        List<Map<String, Object>> recentOrders = shopIds.isEmpty() ? List.of() : jdbc.queryForList("""
                SELECT s.id AS subId, s.order_id AS orderId, s.order_no AS orderNo, s.sub_order_no AS subOrderNo,
                       s.shop_id AS shopId, s.shop_name AS shopName, s.status, s.payable_amount AS payableAmount,
                       s.receiver_name AS receiverName, s.created_at AS createdAt
                FROM order_sub s WHERE s.shop_id IN (%s)
                ORDER BY s.created_at DESC LIMIT 6
                """.formatted(placeholders(shopIds)), shopIds.toArray());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totals", totals);
        data.put("shops", shops);
        data.put("recentOrders", recentOrders);
        return ApiResponse.ok(data);
    }

    private Map<Long, Integer> countMap(String sql, List<Long> ids) {
        Map<Long, Integer> map = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(sql, ids.toArray())) {
            map.put(((Number) r.get("shopId")).longValue(), ((Number) r.get("cnt")).intValue());
        }
        return map;
    }

    private String placeholders(List<Long> ids) {
        return String.join(",", Collections.nCopies(ids.size(), "?"));
    }

    private BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal b) return b;
        return new BigDecimal(o.toString());
    }
}