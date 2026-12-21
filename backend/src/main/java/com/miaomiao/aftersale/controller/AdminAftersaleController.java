package com.miaomiao.aftersale.controller;

import com.miaomiao.aftersale.service.AftersaleService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 平台售后介入接口：查看售后单并对平台介入中的售后单作出裁定 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/aftersales")
@RequirePermission("admin:aftersale:manage")
public class AdminAftersaleController {

    private final AftersaleService aftersaleService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(aftersaleService.adminList(status, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
        return ApiResponse.ok(aftersaleService.adminDetail(id));
    }

    @PostMapping("/{id}/resolve")
    public ApiResponse<Map<String, Object>> resolve(@PathVariable Long id,
                                                    @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.adminResolve(AuthContext.currentUserId(), id, body));
    }
}