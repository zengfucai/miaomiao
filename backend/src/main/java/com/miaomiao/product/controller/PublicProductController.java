package com.miaomiao.product.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.PublicApi;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mall/products")
public class PublicProductController {

    private final ProductService productService;

    @PublicApi
    @GetMapping
    public ApiResponse<PageResult<ProductSpu>> list(@RequestParam(required = false) Long categoryId,
                                                    @RequestParam(required = false) Long shopId,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) BigDecimal minPrice,
                                                    @RequestParam(required = false) BigDecimal maxPrice,
                                                    @RequestParam(required = false) Boolean inStock,
                                                    @RequestParam(required = false) String sort,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(productService.publicList(categoryId, shopId, keyword, minPrice, maxPrice, inStock, sort, page, size));
    }

    @PublicApi
    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long spuId) {
        return ApiResponse.ok(productService.publicDetail(spuId));
    }
}