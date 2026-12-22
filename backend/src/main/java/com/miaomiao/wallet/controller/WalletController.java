package com.miaomiao.wallet.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.wallet.dto.ConfirmTransferRequest;
import com.miaomiao.wallet.dto.CreateRechargeRequest;
import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.entity.WalletRecord;
import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/wallet")
public class WalletController {

    private final WalletService walletService;

    /** 我的钱包概览：余额、累计充值/消费/退款 */
    @GetMapping
    public ApiResponse<Map<String, Object>> overview() {
        return ApiResponse.ok(walletService.overview(AuthContext.currentUserId()));
    }

    /** 流水明细（type=RECHARGE/CONSUME/REFUND，不传查全部） */
    @GetMapping("/records")
    public ApiResponse<PageResult<WalletRecord>> records(@RequestParam(required = false) String type,
                                                         @RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(walletService.listRecords(AuthContext.currentUserId(), type, page, size));
    }

    /** 创建充值单：金额校验 > 0 且不超过上限，状态「待转账」 */
    @PostMapping("/recharge-orders")
    public ApiResponse<RechargeOrder> createRecharge(@RequestBody CreateRechargeRequest req) {
        return ApiResponse.ok(walletService.createRecharge(AuthContext.currentUserId(),
                req == null ? null : req.amount()));
    }

    /** 我的充值单列表 */
    @GetMapping("/recharge-orders")
    public ApiResponse<Map<String, Object>> myRecharges(@RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "10") int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("list", walletService.listMyRecharges(AuthContext.currentUserId(), p, s));
        m.put("total", walletService.countMyRecharges(AuthContext.currentUserId()));
        m.put("page", p);
        m.put("size", s);
        return ApiResponse.ok(m);
    }

    /** 用户点击「我已转账」：填写实际转账金额与时间，待转账 → 待审核 */
    @PostMapping("/recharge-orders/{id}/confirm-transfer")
    public ApiResponse<RechargeOrder> confirmTransfer(@PathVariable Long id,
                                                      @RequestBody ConfirmTransferRequest req) {
        return ApiResponse.ok(walletService.confirmTransfer(
                AuthContext.currentUserId(), id,
                req == null ? null : req.transferAmount(),
                req == null ? null : req.transferTime(),
                req == null ? null : req.transferRemark(),
                req == null ? null : req.transferAccount(),
                req == null ? null : req.proofImageUrl()));
    }

    /** 用户取消待转账的充值单 */
    @PostMapping("/recharge-orders/{id}/cancel")
    public ApiResponse<RechargeOrder> cancelRecharge(@PathVariable Long id) {
        return ApiResponse.ok(walletService.cancelRecharge(AuthContext.currentUserId(), id));
    }
}