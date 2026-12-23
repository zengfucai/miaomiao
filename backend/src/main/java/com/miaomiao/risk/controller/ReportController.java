package com.miaomiao.risk.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 买家举报入口：商品页 / 店铺页 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/reports")
public class ReportController {

    private final RiskService riskService;

    @PostMapping
    public ApiResponse<Void> create(@RequestBody Map<String, Object> body) {
        Long targetId = body.get("targetId") == null ? null : Long.valueOf(String.valueOf(body.get("targetId")));
        riskService.createReport(AuthContext.currentUserId(),
                body.get("targetType") == null ? null : String.valueOf(body.get("targetType")),
                targetId,
                body.get("reason") == null ? null : String.valueOf(body.get("reason")),
                body.get("detail") == null ? null : String.valueOf(body.get("detail")),
                body.get("evidence") == null ? null : String.valueOf(body.get("evidence")));
        return ApiResponse.ok(null);
    }
}
