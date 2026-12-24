package com.miaomiao.operation.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/operation")
@RequirePermission("admin:product:manage")
public class AdminOperationController {

    private final OperationService operationService;

    // ---- 平台优惠券 ----
    @GetMapping("/coupons")
    public ApiResponse<List<Map<String, Object>>> coupons() {
        return ApiResponse.ok(operationService.listPlatformCouponTemplates());
    }

    @PostMapping("/coupons")
    public ApiResponse<Map<String, Object>> createCoupon(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.createCouponTemplate(AuthContext.currentUserId(), null, body));
    }

    @PostMapping("/coupons/{id}/status")
    public ApiResponse<Map<String, Object>> couponStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.updateCouponStatus(AuthContext.currentUserId(), null, id,
                body == null ? null : String.valueOf(body.get("status"))));
    }

    // ---- 营销活动 ----
    @GetMapping("/activities")
    public ApiResponse<List<Map<String, Object>>> activities() {
        return ApiResponse.ok(operationService.listActivities());
    }

    @PostMapping("/activities")
    public ApiResponse<Map<String, Object>> createActivity(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.createActivity(AuthContext.currentUserId(), body));
    }

    @PostMapping("/activities/{id}/status")
    public ApiResponse<Map<String, Object>> activityStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.updateActivityStatus(id, body == null ? null : String.valueOf(body.get("status"))));
    }

    // ---- 首页装修 ----
    @GetMapping("/home-config")
    public ApiResponse<Map<String, Object>> homeConfig() {
        return ApiResponse.ok(operationService.getHomeConfig());
    }

    @PutMapping("/home-config")
    public ApiResponse<Map<String, Object>> updateHomeConfig(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.updateHomeConfig(AuthContext.currentUserId(), body));
    }

    @GetMapping("/home-config/versions")
    public ApiResponse<List<Map<String, Object>>> homeVersions() {
        return ApiResponse.ok(operationService.listHomeVersions());
    }

    @PostMapping("/home-config/versions/{id}/rollback")
    public ApiResponse<Map<String, Object>> rollbackHomeVersion(@PathVariable Long id) {
        return ApiResponse.ok(operationService.rollbackHomeVersion(AuthContext.currentUserId(), id));
    }

    // ---- 统计 ----
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        return ApiResponse.ok(operationService.adminStats());
    }
}