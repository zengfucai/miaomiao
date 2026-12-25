package com.miaomiao.admin.controller;

import com.miaomiao.merchant.entity.MerchantApplication;
import com.miaomiao.merchant.service.MerchantService;
import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import com.miaomiao.security.RequirePermission;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.service.ShopService;
import com.miaomiao.user.dto.AssignRolesRequest;
import com.miaomiao.user.entity.SysPermission;
import com.miaomiao.user.entity.SysRole;
import com.miaomiao.user.mapper.RoleMapper;
import com.miaomiao.user.mapper.UserMapper;
import com.miaomiao.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 平台管理后台接口。所有接口均通过 @RequirePermission 在后端强制校验权限。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserService userService;
    private final RoleMapper roleMapper;
    private final UserMapper userMapper;
    private final MerchantService merchantService;
    private final ShopService shopService;
    private final ShopMapper shopMapper;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;

    @GetMapping("/overview")
    @RequirePermission("admin:overview:view")
    public ApiResponse<Map<String, Object>> overview() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalUsers", userMapper.countAll());
        data.put("normalUsers", userMapper.countByStatus("NORMAL"));
        data.put("disabledUsers", userMapper.countByStatus("DISABLED"));
        data.put("pendingMerchantApplications", merchantService.listApplications("PENDING", 1, 1).getTotal());
        data.put("totalMerchants", count("SELECT COUNT(DISTINCT s.merchant_id) FROM shop s WHERE s.status='OPEN' AND s.merchant_id IS NOT NULL AND s.shop_name NOT LIKE '%测试%' AND s.shop_name NOT LIKE '%阶段%' AND s.shop_name NOT LIKE '%冒烟%' AND s.shop_name NOT LIKE '%验收%'"));
        data.put("pendingShops", count("SELECT COUNT(*) FROM shop WHERE status='PENDING' AND shop_name NOT LIKE '%测试%' AND shop_name NOT LIKE '%阶段%' AND shop_name NOT LIKE '%冒烟%' AND shop_name NOT LIKE '%验收%'"));
        data.put("totalShops", count("SELECT COUNT(*) FROM shop WHERE shop_name NOT LIKE '%测试%' AND shop_name NOT LIKE '%阶段%' AND shop_name NOT LIKE '%冒烟%' AND shop_name NOT LIKE '%验收%'"));
        data.put("openShops", count("""
                SELECT COUNT(*) FROM shop s
                WHERE s.status='OPEN'
                  AND EXISTS (SELECT 1 FROM product_spu p WHERE p.shop_id = s.id AND p.status='ON_SALE')
                """));
        return ApiResponse.ok(data);
    }

    /** 后台侧栏待办角标与首页提醒统一数据源 */
    @GetMapping("/pending-counts")
    @RequirePermission("admin:overview:view")
    public ApiResponse<Map<String, Object>> pendingCounts() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("merchantApplications", count("SELECT COUNT(*) FROM merchant_application WHERE status = 'PENDING'"));
        data.put("shops", count("SELECT COUNT(*) FROM shop WHERE status = 'PENDING'"));
        data.put("products", count("""
                SELECT COUNT(*) FROM product_spu p
                WHERE p.status = 'PENDING_REVIEW'
                   OR EXISTS (SELECT 1 FROM product_revision r WHERE r.spu_id = p.id AND r.status = 'PENDING')
                """));
        data.put("recharges", count("SELECT COUNT(*) FROM recharge_order WHERE status = 'WAITING_REVIEW'"));
        data.put("aftersales", count("SELECT COUNT(*) FROM aftersale WHERE status IN ('PENDING','PLATFORM')"));
        data.put("refunds", count("SELECT COUNT(*) FROM order_sub WHERE status IN ('REFUND_REQUESTED','REFUNDING')"));
        return ApiResponse.ok(data);
    }

    private long count(String sql) {
        Long v = jdbcTemplate.queryForObject(sql, Long.class);
        return v == null ? 0 : v;
    }

    // ---------------- 用户管理 ----------------

    @GetMapping("/users")
    @RequirePermission("admin:user:manage")
    public ApiResponse<PageResult<Map<String, Object>>> users(@RequestParam(required = false) String keyword,
                                                              @RequestParam(required = false) String status,
                                                              @RequestParam(defaultValue = "1") int page,
                                                              @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(userService.searchUsers(keyword, status, page, size));
    }

    @PutMapping("/users/{id}/status")
    @RequirePermission("admin:user:manage")
    public ApiResponse<Void> updateUserStatus(@PathVariable Long id, @RequestBody Map<String, String> body) {
        userService.updateStatus(AuthContext.currentUserId(), id, body.get("status"));
        return ApiResponse.ok();
    }

    @PutMapping("/users/{id}/platform-roles")
    @RequirePermission("admin:role:manage")
    public ApiResponse<Void> assignRoles(@PathVariable Long id, @Valid @RequestBody AssignRolesRequest req) {
        userService.assignPlatformRoles(AuthContext.currentUserId(), id, req.getRoleCodes());
        return ApiResponse.ok();
    }

    @PutMapping("/users/{id}/reset-password")
    @RequirePermission("admin:user:manage")
    public ApiResponse<Void> resetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        userService.resetPassword(AuthContext.currentUserId(), id, body == null ? null : body.get("newPassword"));
        return ApiResponse.ok();
    }

    // ---------------- 角色权限 ----------------

    @GetMapping("/roles")
    @RequirePermission("admin:role:manage")
    public ApiResponse<List<Map<String, Object>>> roles() {
        return ApiResponse.ok(roleMapper.findAll().stream().map(r -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("code", r.getCode());
            item.put("name", r.getName());
            item.put("scope", r.getScope());
            item.put("description", r.getDescription());
            item.put("permissionIds", roleMapper.findPermissionIdsByRoleId(r.getId()));
            return item;
        }).toList());
    }

    @GetMapping("/permissions")
    @RequirePermission("admin:role:manage")
    public ApiResponse<List<SysPermission>> permissions() {
        return ApiResponse.ok(roleMapper.findAllPermissions());
    }

    @PutMapping("/roles/{id}/permissions")
    @RequirePermission("admin:role:manage")
    public ApiResponse<Void> updateRolePermissions(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object raw = body.get("permissionIds");
        List<Long> ids = raw instanceof List<?> list
                ? list.stream().map(o -> Long.valueOf(o.toString())).toList()
                : List.of();
        userService.updateRolePermissions(AuthContext.currentUserId(), id, ids);
        return ApiResponse.ok();
    }

    // ---------------- 商家入驻审核 ----------------

    @GetMapping("/merchant-applications")
    @RequirePermission("admin:merchant:review")
    public ApiResponse<PageResult<MerchantApplication>> merchantApplications(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(merchantService.listApplications(status, page, size));
    }

    @PostMapping("/merchant-applications/{id}/approve")
    @RequirePermission("admin:merchant:review")
    public ApiResponse<Void> approveMerchant(@PathVariable Long id) {
        merchantService.approve(AuthContext.currentUserId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/merchant-applications/{id}/reject")
    @RequirePermission("admin:merchant:review")
    public ApiResponse<Void> rejectMerchant(@PathVariable Long id, @RequestBody Map<String, String> body) {
        merchantService.reject(AuthContext.currentUserId(), id, body.get("reason"));
        return ApiResponse.ok();
    }

    // ---------------- 店铺管理 ----------------

    @GetMapping("/shops")
    @RequirePermission("admin:shop:manage")
    public ApiResponse<PageResult<Shop>> shops(@RequestParam(required = false) String status,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(shopService.adminSearchShops(status, keyword, page, size));
    }

    @PostMapping("/shops")
    @RequirePermission("admin:shop:manage")
    public ApiResponse<Shop> adminCreateShop(@RequestBody Map<String, Object> body) {
        Long merchantId = body.get("merchantId") == null ? null : Long.valueOf(String.valueOf(body.get("merchantId")));
        String shopName = body.get("shopName") == null ? null : String.valueOf(body.get("shopName"));
        String logoUrl = body.get("logoUrl") == null ? null : String.valueOf(body.get("logoUrl"));
        return ApiResponse.ok(shopService.adminCreateShop(AuthContext.currentUserId(), merchantId, shopName, logoUrl));
    }

    @PostMapping("/shops/{id}/approve")
    @RequirePermission("admin:shop:manage")
    public ApiResponse<Void> approveShop(@PathVariable Long id) {
        shopService.approveShop(AuthContext.currentUserId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/shops/{id}/reject")
    @RequirePermission("admin:shop:manage")
    public ApiResponse<Void> rejectShop(@PathVariable Long id, @RequestBody Map<String, String> body) {
        shopService.rejectShop(AuthContext.currentUserId(), id, body.get("reason"));
        return ApiResponse.ok();
    }

    @PutMapping("/shops/{id}/status")
    @RequirePermission("admin:shop:manage")
    public ApiResponse<Void> updateShopStatus(@PathVariable Long id, @RequestBody Map<String, String> body) {
        shopService.adminUpdateShopStatus(AuthContext.currentUserId(), id, body.get("status"), body.get("reason"));
        return ApiResponse.ok();
    }

    // ---------------- 审计与登录日志 ----------------

    @GetMapping("/audit-logs")
    @RequirePermission("admin:audit:view")
    public ApiResponse<PageResult<com.miaomiao.audit.entity.AuditLog>> auditLogs(
            @RequestParam(required = false) String action,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(auditService.search(action, null, page, size));
    }

    @GetMapping("/audit-logs/export")
    @RequirePermission("admin:audit:view")
    public ResponseEntity<byte[]> exportAuditLogs(@RequestParam(required = false) String action) {
        byte[] content = auditService.exportCsv(action).getBytes(StandardCharsets.UTF_8);
        String filename = "audit-logs-" + java.time.LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(content);
    }

    @GetMapping("/audit-logs/alerts")
    @RequirePermission("admin:audit:view")
    public ApiResponse<List<Map<String, Object>>> auditAlerts() {
        return ApiResponse.ok(auditService.alerts());
    }

    @GetMapping("/login-logs")
    @RequirePermission("admin:audit:view")
    public ApiResponse<List<com.miaomiao.user.entity.SysLoginLog>> loginLogs() {
        LoginUser current = AuthContext.require();
        return ApiResponse.ok(userService.recentLoginLogs());
    }
}