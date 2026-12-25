package com.miaomiao.finance.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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

    @PostMapping("/settlements/{id}/freeze")
    public ApiResponse<Map<String, Object>> freezeSettlement(@PathVariable Long id,
                                                             @RequestBody Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(financeService.freezeSettlement(AuthContext.currentUserId(), id, reason));
    }

    @PostMapping("/settlements/{id}/unfreeze")
    public ApiResponse<Map<String, Object>> unfreezeSettlement(@PathVariable Long id,
                                                               @RequestBody Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(financeService.unfreezeSettlement(AuthContext.currentUserId(), id, reason));
    }

    @PostMapping("/settlements/{id}/reversal-review")
    public ApiResponse<Map<String, Object>> reviewSettlementReversal(@PathVariable Long id,
                                                                     @RequestBody(required = false) Map<String, Object> body) {
        String note = body == null || body.get("note") == null ? null : body.get("note").toString();
        return ApiResponse.ok(financeService.reviewSettlementReversal(AuthContext.currentUserId(), id, note));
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

    @PostMapping("/withdrawals/{id}/pay")
    public ApiResponse<Map<String, Object>> payWithdrawal(@PathVariable Long id,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        String voucher = body == null || body.get("voucher") == null ? null : body.get("voucher").toString();
        return ApiResponse.ok(financeService.payWithdrawal(AuthContext.currentUserId(), id, voucher));
    }

    @PutMapping("/withdrawals/{id}/account")
    public ApiResponse<Map<String, Object>> updateWithdrawalAccount(@PathVariable Long id,
                                                                    @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.adminUpdateWithdrawalAccount(AuthContext.currentUserId(), id, body));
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

    @PutMapping("/accounts/{shopId}/payout-account")
    public ApiResponse<Map<String, Object>> updatePayoutAccount(@PathVariable Long shopId,
                                                                 @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(financeService.adminUpdatePayoutAccount(AuthContext.currentUserId(), shopId, body));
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

    // ---------------- CSV 导出 ----------------

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam String type,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) Long shopId,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String ledgerType) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, String> headers = new LinkedHashMap<>();
        switch (type) {
            case "settlements" -> {
                rows = financeService.listSettlements(status, shopId, keyword, 1, 50000).getList();
                put(headers, "settlementNo", "结算单号", "shopName", "店铺", "orderNo", "订单号", "subOrderNo", "子订单号",
                        "goodsAmount", "货款", "freightAmount", "运费", "refundedAmount", "退款", "commissionAmount", "佣金",
                        "settleAmount", "应结金额", "status", "状态", "createdAt", "创建时间");
            }
            case "withdrawals" -> {
                rows = financeService.listWithdrawals(status, shopId, 1, 50000).getList();
                put(headers, "withdrawalNo", "提现单号", "shopName", "店铺", "amount", "金额", "accountName", "收款户名",
                        "bankName", "开户行", "accountNo", "收款账号", "status", "状态", "rejectReason", "驳回原因", "createdAt", "申请时间");
            }
            case "commissions" -> {
                rows = financeService.listCommissions(status, keyword, shopId, 1, 50000).getList();
                put(headers, "orderNo", "订单号", "shopName", "店铺", "spuName", "商品", "ruleName", "规则快照", "rate", "费率",
                        "baseAmount", "基数", "commissionAmount", "佣金", "refundedCommissionAmount", "退款佣金", "netCommission", "净佣金",
                        "status", "状态", "createdAt", "创建时间");
            }
            case "ledger" -> {
                rows = financeService.listLedger(shopId, ledgerType, 1, 50000).getList();
                put(headers, "ledgerNo", "流水号", "shopName", "店铺", "type", "类型", "amount", "金额",
                        "availableChange", "可用变动", "frozenChange", "冻结变动", "availableAfter", "变动后可用", "remark", "备注", "createdAt", "时间");
            }
            case "reconciliations" -> {
                rows = financeService.listReconciliations(1, 50000).getList();
                put(headers, "reconNo", "对账单号", "periodStart", "开始日期", "periodEnd", "结束日期", "paidAmount", "收款",
                        "refundedAmount", "退款", "netCollected", "净收款", "commissionAmount", "佣金", "settlementTotal", "结算总额",
                        "unsettledAmount", "未结算", "checkDiff", "差异", "status", "状态", "createdAt", "生成时间");
            }
            default -> throw new com.miaomiao.common.BusinessException("不支持的导出类型");
        }
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append(String.join(",", headers.values())).append("\r\n");
        for (Map<String, Object> row : rows) {
            boolean first = true;
            for (String key : headers.keySet()) {
                if (!first) sb.append(',');
                first = false;
                Object v = row.get(key);
                String s = v == null ? "" : String.valueOf(v).replace("\"", "\"\"");
                if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) s = "\"" + s + "\"";
                sb.append(s);
            }
            sb.append("\r\n");
        }
        String filename = "miaomiao-finance-" + type + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void put(Map<String, String> headers, String... kv) {
        for (int i = 0; i + 1 < kv.length; i += 2) headers.put(kv[i], kv[i + 1]);
    }}