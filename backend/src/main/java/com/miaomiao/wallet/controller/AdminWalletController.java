package com.miaomiao.wallet.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import com.miaomiao.wallet.dto.ApproveRechargeRequest;
import com.miaomiao.wallet.dto.RejectRequest;
import com.miaomiao.wallet.entity.RechargeOrder;
import com.miaomiao.wallet.entity.WalletRecord;
import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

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

    /** 审核通过：按实际到账金额批准入账；大额需超级管理员二次确认；同一转账备注只能核销一次 */
    @PostMapping("/recharge-orders/{id}/approve")
    public ApiResponse<RechargeOrder> approve(@PathVariable Long id,
                                              @RequestBody(required = false) ApproveRechargeRequest req) {
        return ApiResponse.ok(walletService.approve(AuthContext.currentUserId(), id,
                req == null ? null : req.approvedAmount(),
                req == null ? null : req.confirmLarge(),
                req == null ? null : req.remark(),
                req == null ? null : req.adminPassword()));
    }

    /** 批量审核通过：请求体 {items:[{id, approvedAmount}], confirmLarge, remark} */
    @PostMapping("/recharge-orders/batch-approve")
    @SuppressWarnings("unchecked")
    public ApiResponse<Map<String, Object>> batchApprove(@RequestBody Map<String, Object> body) {
        List<Map<String, Object>> items = body == null ? null : (List<Map<String, Object>>) body.get("items");
        Boolean confirmLarge = body != null && Boolean.TRUE.equals(body.get("confirmLarge"));
        String remark = body == null || body.get("remark") == null ? null : body.get("remark").toString();
        return ApiResponse.ok(walletService.batchApprove(AuthContext.currentUserId(), items, confirmLarge, remark));
    }

    /** 审核驳回：状态置为已驳回，不入账 */
    @PostMapping("/recharge-orders/{id}/reject")
    public ApiResponse<RechargeOrder> reject(@PathVariable Long id, @RequestBody RejectRequest req) {
        return ApiResponse.ok(walletService.reject(AuthContext.currentUserId(), id,
                req == null ? null : req.reason()));
    }

    // ---------------- 超级管理员：喵币账户管理 ----------------

    /** 每个用户的喵币余额（仅超级管理员） */
    @GetMapping("/users")
    @RequirePermission("admin:wallet:adjust")
    public ApiResponse<PageResult<Map<String, Object>>> walletUsers(@RequestParam(required = false) String keyword,
                                                                    @RequestParam(defaultValue = "1") int page,
                                                                    @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(walletService.adminListWallets(keyword, page, size));
    }

    /** 指定用户的充值/消费/退款/人工调整流水 */
    @GetMapping("/users/{userId}/records")
    @RequirePermission("admin:wallet:adjust")
    public ApiResponse<PageResult<WalletRecord>> userRecords(@PathVariable Long userId,
                                                             @RequestParam(required = false) String type,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(walletService.adminListUserRecords(userId, type, page, size));
    }

    /** 人工增减喵币（补单/补偿/扣回）：原因必填，记流水与操作日志 */
    @PostMapping("/users/{userId}/adjust")
    @RequirePermission("admin:wallet:adjust")
    public ApiResponse<Map<String, Object>> adjust(@PathVariable Long userId, @RequestBody Map<String, Object> body) {
        BigDecimal amount = null;
        try {
            if (body != null && body.get("amount") != null) amount = new BigDecimal(body.get("amount").toString());
        } catch (NumberFormatException e) {
            throw new com.miaomiao.common.BusinessException("调整金额格式不正确");
        }
        String direction = body == null || body.get("direction") == null ? null : body.get("direction").toString();
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(walletService.adjustBalance(AuthContext.currentUserId(), userId, amount, direction, reason));
    }
}