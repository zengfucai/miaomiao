package com.miaomiao.wallet.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import com.miaomiao.wallet.dto.RejectRequest;
import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/wallet")
@RequirePermission("admin:finance:manage")
public class AdminWalletController {

    private final WalletService walletService;

    /** 充值审核列表（单号/用户/金额/状态/时间），可按 status 过滤 */
    @GetMapping("/recharge-orders")
    public ApiResponse<PageResult<RechargeOrder>> rechargeOrders(@RequestParam(required = false) String status,
                                                                 @RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(walletService.adminListRecharges(status, page, size));
    }

    /** 审核通过：喵币到账；已处理的单会返回 409 */
    @PostMapping("/recharge-orders/{id}/approve")
    public ApiResponse<RechargeOrder> approve(@PathVariable Long id) {
        return ApiResponse.ok(walletService.approve(AuthContext.currentUserId(), id));
    }

    /** 审核驳回：状态置为已驳回，不入账 */
    @PostMapping("/recharge-orders/{id}/reject")
    public ApiResponse<RechargeOrder> reject(@PathVariable Long id, @RequestBody RejectRequest req) {
        return ApiResponse.ok(walletService.reject(AuthContext.currentUserId(), id,
                req == null ? null : req.reason()));
    }
}