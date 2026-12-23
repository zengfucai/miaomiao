package com.miaomiao.risk.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 商家申诉：店铺被暂停/关闭、商品被冻结后可提交 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/appeals")
public class ShopAppealController {

    private final RiskService riskService;

    @PostMapping
    public ApiResponse<Void> submit(@PathVariable Long shopId, @RequestBody Map<String, Object> body) {
        riskService.submitAppeal(AuthContext.currentUserId(), shopId,
                body.get("targetType") == null ? "SHOP" : String.valueOf(body.get("targetType")),
                body.get("targetId") == null ? shopId : Long.valueOf(String.valueOf(body.get("targetId"))),
                body.get("reason") == null ? null : String.valueOf(body.get("reason")));
        return ApiResponse.ok(null);
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@PathVariable Long shopId) {
        return ApiResponse.ok(riskService.listAppeals(null, shopId));
    }
}
