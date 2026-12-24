package com.miaomiao.aftersale.controller;

import com.miaomiao.aftersale.service.AftersaleService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 买家售后接口 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/aftersales")
public class AftersaleController {

    private final AftersaleService aftersaleService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(aftersaleService.listMy(AuthContext.currentUserId(), status, page, size));
    }

    @PostMapping("/preview")
    public ApiResponse<Map<String, Object>> preview(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.previewRefund(AuthContext.currentUserId(), body));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
        return ApiResponse.ok(aftersaleService.getMy(AuthContext.currentUserId(), id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Map<String, Object>> cancel(@PathVariable Long id) {
        return ApiResponse.ok(aftersaleService.cancel(AuthContext.currentUserId(), id));
    }

    @PostMapping("/{id}/return-shipment")
    public ApiResponse<Map<String, Object>> returnShipment(@PathVariable Long id,
                                                           @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.returnShipment(AuthContext.currentUserId(), id, body));
    }

    @PostMapping("/{id}/platform-intervene")
    public ApiResponse<Map<String, Object>> platformIntervene(@PathVariable Long id,
                                                              @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.applyPlatform(AuthContext.currentUserId(), id, body));
    }
}