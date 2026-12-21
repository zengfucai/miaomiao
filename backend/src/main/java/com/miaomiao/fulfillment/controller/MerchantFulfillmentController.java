package com.miaomiao.fulfillment.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 商家订单履约：子订单查询、多包裹发货 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}")
public class MerchantFulfillmentController {

    private final FulfillmentService fulfillmentService;

    @GetMapping("/sub-orders")
    public ApiResponse<PageResult<Map<String, Object>>> listSubOrders(@PathVariable Long shopId,
                                                                      @RequestParam(required = false) String status,
                                                                      @RequestParam(required = false) String keyword,
                                                                      @RequestParam(defaultValue = "1") int page,
                                                                      @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(fulfillmentService.listShopSubOrders(
                AuthContext.currentUserId(), shopId, status, keyword, page, size));
    }

    @GetMapping("/sub-orders/{subId}")
    public ApiResponse<Map<String, Object>> getSubOrder(@PathVariable Long shopId, @PathVariable Long subId) {
        return ApiResponse.ok(fulfillmentService.getShopSubOrder(AuthContext.currentUserId(), shopId, subId));
    }

    @PostMapping("/sub-orders/{subId}/deliveries")
    public ApiResponse<Map<String, Object>> ship(@PathVariable Long shopId, @PathVariable Long subId,
                                                 @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(fulfillmentService.ship(AuthContext.currentUserId(), shopId, subId, body));
    }
}