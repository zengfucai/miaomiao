package com.miaomiao.merchant.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.merchant.dto.MerchantApplyRequest;
import com.miaomiao.merchant.entity.Merchant;
import com.miaomiao.merchant.entity.MerchantApplication;
import com.miaomiao.merchant.service.MerchantService;
import com.miaomiao.security.AuthContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 商家入驻相关（任意已登录用户都可以申请成为商家）。
 */
@RestController
@RequestMapping("/api/merchant")
@RequiredArgsConstructor
public class MerchantController {

    private final MerchantService merchantService;

    @PostMapping("/apply")
    public ApiResponse<MerchantApplication> apply(@Valid @RequestBody MerchantApplyRequest req) {
        return ApiResponse.ok(merchantService.apply(AuthContext.currentUserId(), req));
    }

    @GetMapping("/applications")
    public ApiResponse<List<MerchantApplication>> myApplications() {
        return ApiResponse.ok(merchantService.myApplications(AuthContext.currentUserId()));
    }

    @GetMapping("/my")
    public ApiResponse<Merchant> myMerchant() {
        return ApiResponse.ok(merchantService.myMerchant(AuthContext.currentUserId()));
    }
}