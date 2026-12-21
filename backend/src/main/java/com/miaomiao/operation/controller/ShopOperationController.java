package com.miaomiao.operation.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}")
public class ShopOperationController {

    private final OperationService operationService;

    // ---- 店铺优惠券 ----
    @GetMapping("/coupons")
    public ApiResponse<List<Map<String, Object>>> coupons(@PathVariable Long shopId) {
        operationService.verifyShopManage(AuthContext.currentUserId(), shopId);
        return ApiResponse.ok(operationService.listCouponTemplates(shopId));
    }

    @PostMapping("/coupons")
    public ApiResponse<Map<String, Object>> createCoupon(@PathVariable Long shopId, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.createCouponTemplate(AuthContext.currentUserId(), shopId, body));
    }

    @PostMapping("/coupons/{id}/status")
    public ApiResponse<Map<String, Object>> couponStatus(@PathVariable Long shopId, @PathVariable Long id,
                                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.updateCouponStatus(AuthContext.currentUserId(), shopId, id,
                body == null ? null : String.valueOf(body.get("status"))));
    }

    // ---- 店铺评价 ----
    @GetMapping("/reviews")
    public ApiResponse<PageResult<Map<String, Object>>> reviews(@PathVariable Long shopId,
                                                                @RequestParam(defaultValue = "1") int page,
                                                                @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(operationService.shopReviews(AuthContext.currentUserId(), shopId, page, size));
    }

    @PostMapping("/reviews/{reviewId}/reply")
    public ApiResponse<Map<String, Object>> reply(@PathVariable Long shopId, @PathVariable Long reviewId,
                                                  @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.replyReview(AuthContext.currentUserId(), shopId, reviewId,
                body == null ? null : String.valueOf(body.get("reply"))));
    }
}