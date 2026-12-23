package com.miaomiao.finance.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/finance")
public class ShopFinanceController {

    private final FinanceService financeService;

    @GetMapping("/account")
    public ApiResponse<Map<String, Object>> account(@PathVariable Long shopId) {
        return ApiResponse.ok(financeService.accountSummary(AuthContext.currentUserId(), shopId));
    }

    @GetMapping("/commissions")
    public ApiResponse<PageResult<Map<String, Object>>> commissions(@PathVariable Long shopId,
                                                                    @RequestParam(required = false) String status,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.shopCommissions(AuthContext.currentUserId(), shopId, status, page, size));
    }

    @GetMapping("/settlements")
    public ApiResponse<PageResult<Map<String, Object>>> settlements(@PathVariable Long shopId,
                                                                    @RequestParam(required = false) String status,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.shopSettlements(AuthContext.currentUserId(), shopId, status, page, size));
    }

    @GetMapping("/withdrawals")
    public ApiResponse<PageResult<Map<String, Object>>> withdrawals(@PathVariable Long shopId,
                                                                    @RequestParam(required = false) String status,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.shopWithdrawals(AuthContext.currentUserId(), shopId, status, page, size));
    }

    @PostMapping("/withdrawals")
    public ApiResponse<Map<String, Object>> applyWithdrawal(@PathVariable Long shopId,
                                                            @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.applyWithdrawal(AuthContext.currentUserId(), shopId, body));
    }

    @GetMapping("/payout-settings")
    public ApiResponse<Map<String, Object>> payoutSettings(@PathVariable Long shopId) {
        return ApiResponse.ok(financeService.payoutSettings(AuthContext.currentUserId(), shopId));
    }

    @PutMapping("/payout-settings")
    public ApiResponse<Map<String, Object>> savePayoutSettings(@PathVariable Long shopId,
                                                              @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.savePayoutSettings(AuthContext.currentUserId(), shopId, body));
    }

    @GetMapping("/ledger")
    public ApiResponse<PageResult<Map<String, Object>>> ledger(@PathVariable Long shopId,
                                                               @RequestParam(required = false) String type,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.shopLedger(AuthContext.currentUserId(), shopId, type, page, size));
    }
}