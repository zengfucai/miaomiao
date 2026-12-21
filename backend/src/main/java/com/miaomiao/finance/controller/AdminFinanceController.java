package com.miaomiao.finance.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/finance")
@RequirePermission("admin:finance:manage")
public class AdminFinanceController {

    private final FinanceService financeService;

    @GetMapping("/overview")
    public ApiResponse<Map<String, Object>> overview() {
        return ApiResponse.ok(financeService.overview());
    }

    // ---------------- 佣金规则 ----------------

    @GetMapping("/commission-rules")
    public ApiResponse<List<Map<String, Object>>> rules() {
        return ApiResponse.ok(financeService.listRules());
    }

    @PostMapping("/commission-rules")
    public ApiResponse<Map<String, Object>> createRule(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.createRule(AuthContext.currentUserId(), body));
    }

    @PutMapping("/commission-rules/{id}")
    public ApiResponse<Map<String, Object>> updateRule(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.updateRule(AuthContext.currentUserId(), id, body));
    }

    // ---------------- 佣金快照 / 结算 / 提现 / 流水 ----------------

    @GetMapping("/commissions")
    public ApiResponse<PageResult<Map<String, Object>>> commissions(@RequestParam(required = false) String status,
                                                                    @RequestParam(required = false) String keyword,
                                                                    @RequestParam(required = false) Long shopId,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.listCommissions(status, keyword, shopId, page, size));
    }

    @GetMapping("/settlements")
    public ApiResponse<PageResult<Map<String, Object>>> settlements(@RequestParam(required = false) String status,
                                                                    @RequestParam(required = false) Long shopId,
                                                                    @RequestParam(required = false) String keyword,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.listSettlements(status, shopId, keyword, page, size));
    }

    @PostMapping("/settlements/{id}/settle")
    public ApiResponse<Map<String, Object>> settle(@PathVariable Long id) {
        return ApiResponse.ok(financeService.settle(AuthContext.currentUserId(), id));
    }

    @GetMapping("/withdrawals")
    public ApiResponse<PageResult<Map<String, Object>>> withdrawals(@RequestParam(required = false) String status,
                                                                    @RequestParam(required = false) Long shopId,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.listWithdrawals(status, shopId, page, size));
    }

    @PostMapping("/withdrawals/{id}/approve")
    public ApiResponse<Map<String, Object>> approveWithdrawal(@PathVariable Long id) {
        return ApiResponse.ok(financeService.approveWithdrawal(AuthContext.currentUserId(), id));
    }

    @PostMapping("/withdrawals/{id}/reject")
    public ApiResponse<Map<String, Object>> rejectWithdrawal(@PathVariable Long id,
                                                             @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(financeService.rejectWithdrawal(AuthContext.currentUserId(), id, reason));
    }

    @GetMapping("/ledger")
    public ApiResponse<PageResult<Map<String, Object>>> ledger(@RequestParam(required = false) Long shopId,
                                                               @RequestParam(required = false) String type,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.listLedger(shopId, type, page, size));
    }

    @GetMapping("/accounts/{shopId}")
    public ApiResponse<Map<String, Object>> account(@PathVariable Long shopId) {
        return ApiResponse.ok(financeService.adminAccountSummary(shopId));
    }

    // ---------------- 对账 ----------------

    @PostMapping("/reconciliations/generate")
    public ApiResponse<Map<String, Object>> generateReconciliation(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.generateReconciliation(AuthContext.currentUserId(), body));
    }

    @GetMapping("/reconciliations")
    public ApiResponse<PageResult<Map<String, Object>>> reconciliations(@RequestParam(defaultValue = "1") int page,
                                                                        @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(financeService.listReconciliations(page, size));
    }

    @GetMapping("/reconciliations/{id}")
    public ApiResponse<Map<String, Object>> reconciliation(@PathVariable Long id) {
        return ApiResponse.ok(financeService.findReconciliation(id));
    }
}