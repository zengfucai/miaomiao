package com.miaomiao.aftersale.controller;

import com.miaomiao.aftersale.service.AftersaleService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 商家售后处理接口：同意/驳回/确认收到退货（退款或换货重发） */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/aftersales")
public class ShopAftersaleController {

    private final AftersaleService aftersaleService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@PathVariable Long shopId,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String keyword,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(aftersaleService.listByShop(
                AuthContext.currentUserId(), shopId, status, keyword, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long shopId, @PathVariable Long id) {
        return ApiResponse.ok(aftersaleService.getShopAfterSale(AuthContext.currentUserId(), shopId, id));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<Map<String, Object>> approve(@PathVariable Long shopId, @PathVariable Long id,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.merchantApprove(AuthContext.currentUserId(), shopId, id, body));
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<Map<String, Object>> reject(@PathVariable Long shopId, @PathVariable Long id,
                                                   @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.merchantReject(AuthContext.currentUserId(), shopId, id, body));
    }

    @PostMapping("/{id}/confirm-return")
    public ApiResponse<Map<String, Object>> confirmReturn(@PathVariable Long shopId, @PathVariable Long id,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.merchantConfirmReturn(AuthContext.currentUserId(), shopId, id, body));
    }
}