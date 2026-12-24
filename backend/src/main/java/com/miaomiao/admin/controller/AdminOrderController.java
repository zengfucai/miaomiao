package com.miaomiao.admin.controller;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.PrivacyMask;
import com.miaomiao.common.WebUtils;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import com.miaomiao.user.mapper.RoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
@RequirePermission("admin:order:manage")
public class AdminOrderController {

    private final JdbcTemplate jdbc;
    private final OrderService orderService;
    private final RoleMapper roleMapper;
    private final AuditService auditService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (m.order_no LIKE ? OR u.username LIKE ? OR u.nickname LIKE ?) ");
            String k = "%" + keyword.trim() + "%";
            args.add(k); args.add(k); args.add(k);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND m.status = ? ");
            args.add(status.trim());
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM order_main m LEFT JOIN sys_user u ON u.id = m.user_id" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(s);
        pageArgs.add((p - 1) * s);
        String sql = """
                SELECT m.id, m.order_no, m.user_id, m.status, m.payable_amount, m.paid_amount, m.refunded_amount, m.payment_method,
                       m.created_at, m.paid_at, u.username, u.nickname,
                       (SELECT COUNT(*) FROM order_sub sub WHERE sub.order_id = m.id) AS shop_count,
                       (SELECT COUNT(*) FROM order_item it JOIN order_sub sub ON sub.id = it.sub_order_id WHERE sub.order_id = m.id) AS item_count
                FROM order_main m LEFT JOIN sys_user u ON u.id = m.user_id
                """ + where + " ORDER BY m.id DESC LIMIT ? OFFSET ?";
        List<Map<String, Object>> list = jdbc.query(sql, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("orderNo", rs.getString("order_no"));
            m.put("userId", rs.getLong("user_id"));
            m.put("username", rs.getString("username"));
            m.put("nickname", rs.getString("nickname"));
            m.put("status", rs.getString("status"));
            m.put("payableAmount", rs.getBigDecimal("payable_amount"));
            m.put("paidAmount", rs.getBigDecimal("paid_amount"));
            m.put("refundedAmount", rs.getBigDecimal("refunded_amount"));
            m.put("paymentMethod", rs.getString("payment_method"));
            m.put("createdAt", rs.getTimestamp("created_at"));
            m.put("paidAt", rs.getTimestamp("paid_at"));
            m.put("shopCount", rs.getInt("shop_count"));
            m.put("itemCount", rs.getInt("item_count"));
            return m;
        }, pageArgs.toArray());
        return ApiResponse.ok(new PageResult<>(list, total == null ? 0 : total, p, s));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
        List<Map<String, Object>> mains = jdbc.queryForList("""
                SELECT m.*, u.username, u.nickname
                FROM order_main m LEFT JOIN sys_user u ON u.id = m.user_id WHERE m.id = ?
                """, id);
        if (mains.isEmpty()) throw new com.miaomiao.common.BusinessException(404, "订单不存在");
        Map<String, Object> main = mains.get(0);
        boolean fullReceiver = roleMapper.countUserRole(AuthContext.currentUserId(), "SUPER_ADMIN") > 0;
        maskReceiver(main, fullReceiver);
        if (fullReceiver) {
            auditService.record("ORDER_RECEIVER_VIEW", "ORDER", id,
                    "超级管理员查看订单完整收货信息", WebUtils.currentIp());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", main);
        result.put("receiverMasked", !fullReceiver);
        result.put("receiverPolicy", fullReceiver
                ? "超级管理员可查看完整收货信息，查看行为记入后台操作日志"
                : "当前账号仅可查看脱敏收货信息；完整姓名、手机号和门牌号仅超级管理员可见");
        List<Map<String, Object>> subs = jdbc.queryForList("SELECT * FROM order_sub WHERE order_id = ? ORDER BY id", id);
        for (Map<String, Object> sub : subs) {
            maskReceiver(sub, fullReceiver);
            Object subId = sub.get("id");
            sub.put("items", jdbc.queryForList("""
                    SELECT it.*, p.name AS spu_name
                    FROM order_item it LEFT JOIN product_spu p ON p.id = it.spu_id
                    WHERE it.sub_order_id = ? ORDER BY it.id
                    """, subId));
            sub.put("deliveries", jdbc.queryForList("SELECT * FROM order_delivery WHERE sub_order_id = ? ORDER BY id", subId));
        }
        result.put("subs", subs);
        result.put("logs", jdbc.queryForList(
                "SELECT * FROM order_status_log WHERE order_id = ? ORDER BY id DESC", id));
        return ApiResponse.ok(result);
    }

    private void maskReceiver(Map<String, Object> row, boolean fullReceiver) {
        if (fullReceiver || row == null) {
            return;
        }
        row.put("receiver_name", PrivacyMask.name(stringValue(row.get("receiver_name"))));
        row.put("receiver_phone", PrivacyMask.phone(stringValue(row.get("receiver_phone"))));
        row.put("receiver_address", PrivacyMask.address(stringValue(row.get("receiver_address"))));
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 后台改状态：待支付可取消，已支付可纠正为已发货/已完成 */
    @PostMapping("/{id}/status")
    @RequirePermission("admin:order:manage")
    public ApiResponse<Map<String, Object>> updateStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String status = body == null || body.get("status") == null ? null : body.get("status").toString();
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(orderService.adminUpdateStatus(AuthContext.currentUserId(), id, status, reason));
    }

    /** 后台强制退款：拥有 admin:order:refund 的岗位可操作，逐子单联动财务后退剩余实付（含运费）到喵币钱包 */
    @PostMapping("/{id}/force-refund")
    @RequirePermission("admin:order:refund")
    public ApiResponse<Map<String, Object>> forceRefund(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(orderService.adminForceRefund(AuthContext.currentUserId(), id, reason));
    }
}
