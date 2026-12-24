package com.miaomiao.product.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.dto.ProductRequest;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.service.ShopAccessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/products")
public class SellerProductController {

    private final ProductService productService;
    private final ShopAccessService shopAccess;

    @GetMapping
    public ApiResponse<PageResult<ProductSpu>> list(@PathVariable Long shopId,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "10") int size) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        return ApiResponse.ok(productService.listShopProducts(
                AuthContext.currentUserId(), shopId, status, keyword, page, size));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@PathVariable Long shopId,
                                                   @Valid @RequestBody ProductRequest req) {
        return ApiResponse.ok(productService.createProduct(AuthContext.currentUserId(), shopId, req));
    }

    @PostMapping("/brands")
    public ApiResponse<Map<String, Object>> ensureBrand(@PathVariable Long shopId, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(productService.ensureBrand(AuthContext.currentUserId(), shopId,
                body.get("name") == null ? null : String.valueOf(body.get("name"))));
    }

    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long shopId, @PathVariable Long spuId) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        return ApiResponse.ok(productService.getSellerProductDetail(AuthContext.currentUserId(), shopId, spuId));
    }

    @PutMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> update(@PathVariable Long shopId, @PathVariable Long spuId,
                                                   @Valid @RequestBody ProductRequest req) {
        return ApiResponse.ok(productService.updateProduct(AuthContext.currentUserId(), shopId, spuId, req));
    }

    @PostMapping("/{spuId}/submit")
    public ApiResponse<Map<String, Object>> submit(@PathVariable Long shopId, @PathVariable Long spuId) {
        return ApiResponse.ok(productService.submitReview(AuthContext.currentUserId(), shopId, spuId));
    }

    @PostMapping("/{spuId}/publish")
    public ApiResponse<Map<String, Object>> publish(@PathVariable Long shopId, @PathVariable Long spuId) {
        return ApiResponse.ok(productService.publish(AuthContext.currentUserId(), shopId, spuId));
    }

    @PostMapping("/{spuId}/off-sale")
    public ApiResponse<Map<String, Object>> offSale(@PathVariable Long shopId, @PathVariable Long spuId) {
        return ApiResponse.ok(productService.offSale(AuthContext.currentUserId(), shopId, spuId));
    }
}