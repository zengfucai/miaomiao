package com.miaomiao.product.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/products")
@RequirePermission("admin:product:review")
public class AdminProductController {

    private final ProductService productService;

    @GetMapping
    public ApiResponse<PageResult<ProductSpu>> list(@RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(productService.listReviewProducts(status, keyword, page, size));
    }

    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long spuId) {
        return ApiResponse.ok(productService.adminProductDetail(spuId));
    }

    @PostMapping("/{spuId}/review")
    public ApiResponse<ProductSpu> review(@PathVariable Long spuId, @RequestBody Map<String, Object> body) {
        boolean approve = Boolean.TRUE.equals(body.get("approve"))
                || "true".equalsIgnoreCase(String.valueOf(body.get("approve")));
        String reason = body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(productService.review(spuId, approve, reason));
    }

    @PostMapping("/{spuId}/freeze")
    public ApiResponse<ProductSpu> freeze(@PathVariable Long spuId, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(productService.freeze(spuId, body.get("reason") == null ? null : body.get("reason").toString()));
    }

    @PostMapping("/{spuId}/unfreeze")
    public ApiResponse<ProductSpu> unfreeze(@PathVariable Long spuId, @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(productService.unfreeze(spuId, reason));
    }

    @GetMapping("/{spuId}/revision")
    public ApiResponse<Map<String, Object>> revision(@PathVariable Long spuId) {
        return ApiResponse.ok(productService.latestPendingRevision(spuId));
    }

    @PostMapping("/{spuId}/revision/review")
    public ApiResponse<Void> reviewRevision(@PathVariable Long spuId, @RequestBody Map<String, Object> body) {
        boolean approve = Boolean.TRUE.equals(body.get("approve"))
                || "true".equalsIgnoreCase(String.valueOf(body.get("approve")));
        String reason = body.get("reason") == null ? null : body.get("reason").toString();
        productService.reviewRevision(com.miaomiao.security.AuthContext.get().getUserId(), spuId, approve, reason);
        return ApiResponse.ok(null);
    }
}