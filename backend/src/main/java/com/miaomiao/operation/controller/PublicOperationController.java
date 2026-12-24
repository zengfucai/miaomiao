package com.miaomiao.operation.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.security.PublicApi;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mall")
public class PublicOperationController {

    private final OperationService operationService;

    @PublicApi
    @GetMapping("/coupons")
    public ApiResponse<List<Map<String, Object>>> availableCoupons(@RequestParam(required = false) Long shopId) {
        return ApiResponse.ok(operationService.availableCoupons(shopId));
    }

    @PublicApi
    @GetMapping("/home-content")
    public ApiResponse<Map<String, Object>> homeContent() {
        return ApiResponse.ok(operationService.homeContent());
    }

    @PublicApi
    @GetMapping("/activities")
    public ApiResponse<List<Map<String, Object>>> activities() {
        return ApiResponse.ok(operationService.activeActivities());
    }

    @PublicApi
    @GetMapping("/products/{spuId}/reviews")
    public ApiResponse<Map<String, Object>> productReviews(@PathVariable Long spuId,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "10") int size,
                                                           @RequestParam(required = false) Integer ratingMin,
                                                           @RequestParam(required = false) Integer ratingMax,
                                                           @RequestParam(required = false) Boolean hasImages) {
        return ApiResponse.ok(operationService.productReviews(spuId, page, size, ratingMin, ratingMax, hasImages,
                AuthContext.get() == null ? null : AuthContext.get().getUserId()));
    }
}