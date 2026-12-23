package com.miaomiao.qa.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.qa.service.QaService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.PublicApi;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ProductQaController {

    private final QaService qaService;

    @PublicApi
    @GetMapping("/mall/products/{spuId}/qa")
    public ApiResponse<PageResult<Map<String, Object>>> publicList(@PathVariable Long spuId,
                                                                   @RequestParam(defaultValue = "1") int page,
                                                                   @RequestParam(defaultValue = "5") int size) {
        return ApiResponse.ok(qaService.listPublic(spuId, page, size));
    }

    @PostMapping("/products/{spuId}/qa")
    public ApiResponse<Map<String, Object>> ask(@PathVariable Long spuId, @RequestBody Map<String, Object> body) {
        Object q = body == null ? null : body.get("question");
        return ApiResponse.ok(qaService.ask(AuthContext.currentUserId(), spuId, q == null ? null : q.toString()));
    }

    @GetMapping("/shops/{shopId}/qa")
    public ApiResponse<PageResult<Map<String, Object>>> shopList(@PathVariable Long shopId,
                                                                 @RequestParam(required = false) String status,
                                                                 @RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(qaService.listShop(AuthContext.currentUserId(), shopId, status, page, size));
    }

    @PostMapping("/shops/{shopId}/qa/{id}/answer")
    public ApiResponse<Void> answer(@PathVariable Long shopId, @PathVariable Long id,
                                    @RequestBody Map<String, Object> body) {
        Object a = body == null ? null : body.get("answer");
        qaService.answer(AuthContext.currentUserId(), shopId, id, a == null ? null : a.toString());
        return ApiResponse.ok(null);
    }
}
