package com.miaomiao.operation.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class UserOperationController {

    private final OperationService operationService;

    @PostMapping("/coupons/{templateId}/claim")
    public ApiResponse<Map<String, Object>> claim(@PathVariable Long templateId) {
        return ApiResponse.ok(operationService.claimCoupon(AuthContext.currentUserId(), templateId));
    }

    @GetMapping("/coupons/mine")
    public ApiResponse<List<Map<String, Object>>> myCoupons(@RequestParam(required = false) String status) {
        return ApiResponse.ok(operationService.myCoupons(AuthContext.currentUserId(), status));
    }

    @PostMapping("/orders/{orderId}/reviews")
    public ApiResponse<List<Map<String, Object>>> createReviews(@PathVariable Long orderId,
                                                               @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(operationService.createReviews(AuthContext.currentUserId(), orderId, body));
    }

    @PostMapping("/reviews/{reviewId}/append")
    public ApiResponse<Map<String, Object>> appendReview(@PathVariable Long reviewId,
                                                         @RequestBody Map<String, Object> body) {
        String content = body == null ? null : String.valueOf(body.getOrDefault("content", ""));
        List<String> images = new ArrayList<>();
        if (body != null && body.get("images") instanceof List<?> raw) {
            for (Object o : raw) if (o != null) images.add(String.valueOf(o));
        }
        return ApiResponse.ok(operationService.appendReview(AuthContext.currentUserId(), reviewId, content, images));
    }

    @GetMapping("/reviews/mine")
    public ApiResponse<PageResult<Map<String, Object>>> myReviews(@RequestParam(defaultValue = "1") int page,
                                                                  @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(operationService.myReviews(AuthContext.currentUserId(), page, size));
    }

    @GetMapping("/notifications")
    public ApiResponse<PageResult<Map<String, Object>>> notifications(@RequestParam(defaultValue = "1") int page,
                                                                      @RequestParam(defaultValue = "10") int size,
                                                                      @RequestParam(required = false) String category) {
        return ApiResponse.ok(operationService.listNotifications(AuthContext.currentUserId(), page, size, category));
    }

    @GetMapping("/notifications/unread-count")
    public ApiResponse<Map<String, Object>> unreadCount(@RequestParam(required = false) String category) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("count", operationService.unreadCount(AuthContext.currentUserId(), category));
        result.put("categories", operationService.unreadCountByCategory(AuthContext.currentUserId()));
        return ApiResponse.ok(result);
    }

    @PostMapping("/notifications/{id}/read")
    public ApiResponse<Void> markRead(@PathVariable Long id) {
        operationService.markRead(AuthContext.currentUserId(), id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/notifications/read-all")
    public ApiResponse<Void> markAllRead() {
        operationService.markAllRead(AuthContext.currentUserId());
        return ApiResponse.ok(null);
    }
}