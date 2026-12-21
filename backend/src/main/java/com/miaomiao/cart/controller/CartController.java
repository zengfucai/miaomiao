package com.miaomiao.cart.controller;

import com.miaomiao.cart.service.CartService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;

    @GetMapping
    public ApiResponse<Map<String, Object>> getCart(@RequestParam(required = false) String regionCode) {
        return ApiResponse.ok(cartService.getCart(AuthContext.currentUserId(), regionCode));
    }

    @GetMapping("/count")
    public ApiResponse<Map<String, Object>> count() {
        return ApiResponse.ok(cartService.count(AuthContext.currentUserId()));
    }

    @PostMapping("/items")
    public ApiResponse<Map<String, Object>> addItem(@RequestBody Map<String, Object> body) {
        Long skuId = body.get("skuId") == null ? null : Long.valueOf(body.get("skuId").toString());
        Integer quantity = body.get("quantity") == null ? 1 : Integer.valueOf(body.get("quantity").toString());
        return ApiResponse.ok(cartService.addItem(AuthContext.currentUserId(), skuId, quantity));
    }

    @PutMapping("/items/{itemId}")
    public ApiResponse<Map<String, Object>> updateItem(@PathVariable Long itemId,
                                                       @RequestBody Map<String, Object> body) {
        Integer quantity = body.get("quantity") == null ? null : Integer.valueOf(body.get("quantity").toString());
        Boolean checked = body.get("checked") == null ? null : Boolean.valueOf(body.get("checked").toString());
        return ApiResponse.ok(cartService.updateItem(AuthContext.currentUserId(), itemId, quantity, checked));
    }

    @DeleteMapping("/items/{itemId}")
    public ApiResponse<Map<String, Object>> removeItem(@PathVariable Long itemId) {
        return ApiResponse.ok(cartService.removeItem(AuthContext.currentUserId(), itemId));
    }

    @PostMapping("/check-all")
    public ApiResponse<Map<String, Object>> checkAll(@RequestBody Map<String, Object> body) {
        boolean checked = body.get("checked") != null && Boolean.parseBoolean(body.get("checked").toString());
        return ApiResponse.ok(cartService.checkAll(AuthContext.currentUserId(), checked));
    }

    @DeleteMapping("/checked")
    public ApiResponse<Map<String, Object>> removeChecked() {
        return ApiResponse.ok(cartService.removeChecked(AuthContext.currentUserId()));
    }

    @PostMapping("/remove-batch")
    public ApiResponse<Map<String, Object>> removeBatch(@RequestBody Map<String, Object> body) {
        List<Long> ids = new java.util.ArrayList<>();
        Object raw = body.get("ids");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) ids.add(Long.valueOf(o.toString()));
            }
        }
        return ApiResponse.ok(cartService.removeBatch(AuthContext.currentUserId(), ids));
    }
}