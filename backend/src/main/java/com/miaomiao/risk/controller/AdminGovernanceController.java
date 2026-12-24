package com.miaomiao.risk.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 后台监管：异常清单、举报、申诉、店铺监管详情与定时任务状态 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin")
@RequirePermission("admin:exception:manage")
public class AdminGovernanceController {

    private final RiskService riskService;

    @GetMapping("/exceptions")
    public ApiResponse<PageResult<Map<String, Object>>> exceptions(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(riskService.listExceptions(type, status, keyword, page, size));
    }

    @PostMapping("/exceptions/{id}/resolve")
    public ApiResponse<Void> resolveException(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        riskService.resolveException(AuthContext.currentUserId(), id,
                string(body.get("action")), string(body.get("remark")));
        return ApiResponse.ok(null);
    }

    @GetMapping("/reports")
    public ApiResponse<PageResult<Map<String, Object>>> reports(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(riskService.listReports(status, page, size));
    }

    @PostMapping("/reports/{id}/resolve")
    public ApiResponse<Void> resolveReport(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        riskService.resolveReport(AuthContext.currentUserId(), id, string(body.get("action")), string(body.get("remark")));
        return ApiResponse.ok(null);
    }

    @GetMapping("/appeals")
    public ApiResponse<List<Map<String, Object>>> appeals(@RequestParam(required = false) String status,
                                                          @RequestParam(required = false) Long shopId) {
        return ApiResponse.ok(riskService.listAppeals(status, shopId));
    }

    @PostMapping("/appeals/{id}/resolve")
    public ApiResponse<Void> resolveAppeal(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        riskService.resolveAppeal(AuthContext.currentUserId(), id,
                Boolean.parseBoolean(String.valueOf(body.get("approve"))), string(body.get("remark")));
        return ApiResponse.ok(null);
    }

    @GetMapping("/shops/{shopId}/governance")
    public ApiResponse<Map<String, Object>> shopGovernance(@PathVariable Long shopId) {
        return ApiResponse.ok(riskService.adminShopDetail(shopId));
    }

    @PostMapping("/shops/{shopId}/listing-limit/clear")
    public ApiResponse<Void> clearListingLimit(@PathVariable Long shopId, @RequestBody Map<String, Object> body) {
        riskService.clearListingLimit(AuthContext.currentUserId(), shopId, string(body.get("remark")));
        return ApiResponse.ok(null);
    }

    @GetMapping("/governance/summary")
    public ApiResponse<Map<String, Object>> summary() {
        return ApiResponse.ok(riskService.summary());
    }

    private String string(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}

