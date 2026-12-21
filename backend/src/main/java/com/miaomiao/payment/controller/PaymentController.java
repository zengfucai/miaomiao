package com.miaomiao.payment.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    /** 线下转账收款信息（需登录） */
    @GetMapping("/offline-info")
    public ApiResponse<Map<String, Object>> offlineInfo() {
        return ApiResponse.ok(paymentService.offlineInfo());
    }
}