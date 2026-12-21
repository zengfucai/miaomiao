package com.miaomiao.product.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.PublicApi;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mall/products")
public class PublicProductController {

    private final ProductService productService;

    @PublicApi
    @GetMapping
    public ApiResponse<PageResult<ProductSpu>> list(@RequestParam(required = false) Long categoryId,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String sort,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(productService.publicList(categoryId, keyword, sort, page, size));
    }

    @PublicApi
    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long spuId) {
        return ApiResponse.ok(productService.publicDetail(spuId));
    }
}