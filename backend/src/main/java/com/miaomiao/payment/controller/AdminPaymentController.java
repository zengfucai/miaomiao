package com.miaomiao.payment.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.payment.entity.PaymentRecord;
import com.miaomiao.payment.service.PaymentService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/payments")
@RequirePermission("admin:finance:manage")
public class AdminPaymentController {

    private final PaymentService paymentService;

    /** 线下转账支付单列表（默认全部，可按 status=PENDING/SUCCESS/FAILED 过滤） */
    @GetMapping("/offline")
    public ApiResponse<PageResult<PaymentRecord>> listOffline(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(paymentService.listOffline(status, page, size));
    }

    @PostMapping("/offline/{paymentId}/approve")
    public ApiResponse<Map<String, Object>> approve(@PathVariable Long paymentId) {
        return ApiResponse.ok(paymentService.approveOffline(AuthContext.currentUserId(), paymentId));
    }

    @PostMapping("/offline/{paymentId}/reject")
    public ApiResponse<Map<String, Object>> reject(@PathVariable Long paymentId,
                                                   @RequestBody Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(paymentService.rejectOffline(AuthContext.currentUserId(), paymentId, reason));
    }
}