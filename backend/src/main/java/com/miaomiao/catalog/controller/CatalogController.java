package com.miaomiao.catalog.controller;

import com.miaomiao.catalog.entity.ProductBrand;
import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.service.CatalogService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.PublicApi;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class CatalogController {

    private final CatalogService catalogService;

    // ---------------- 公开接口 ----------------

    @PublicApi
    @GetMapping("/api/catalog/categories/tree")
    public ApiResponse<List<ProductCategory>> publicCategoryTree() {
        return ApiResponse.ok(catalogService.publicCategoryTree());
    }

    @PublicApi
    @GetMapping("/api/catalog/brands")
    public ApiResponse<List<ProductBrand>> publicBrands() {
        return ApiResponse.ok(catalogService.listBrands(true));
    }

    // ---------------- 平台管理 ----------------

    @GetMapping("/api/admin/categories")
    @RequirePermission("admin:category:manage")
    public ApiResponse<List<ProductCategory>> adminCategories() {
        return ApiResponse.ok(catalogService.categoryTree(false));
    }

    @PostMapping("/api/admin/categories")
    @RequirePermission("admin:category:manage")
    public ApiResponse<ProductCategory> createCategory(@RequestBody ProductCategory req) {
        return ApiResponse.ok(catalogService.createCategory(req));
    }

    @PutMapping("/api/admin/categories/{id}")
    @RequirePermission("admin:category:manage")
    public ApiResponse<ProductCategory> updateCategory(@PathVariable Long id, @RequestBody ProductCategory req) {
        return ApiResponse.ok(catalogService.updateCategory(id, req));
    }

    @GetMapping("/api/admin/brands")
    @RequirePermission("admin:brand:manage")
    public ApiResponse<List<ProductBrand>> adminBrands() {
        return ApiResponse.ok(catalogService.listBrands(false));
    }

    @PostMapping("/api/admin/brands")
    @RequirePermission("admin:brand:manage")
    public ApiResponse<ProductBrand> createBrand(@RequestBody ProductBrand req) {
        return ApiResponse.ok(catalogService.createBrand(req));
    }

    @PutMapping("/api/admin/brands/{id}")
    @RequirePermission("admin:brand:manage")
    public ApiResponse<ProductBrand> updateBrand(@PathVariable Long id, @RequestBody ProductBrand req) {
        return ApiResponse.ok(catalogService.updateBrand(id, req));
    }
}