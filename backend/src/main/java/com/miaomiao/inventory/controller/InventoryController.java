package com.miaomiao.inventory.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.inventory.entity.InventoryFlow;
import com.miaomiao.inventory.entity.SkuInventory;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/skus/{skuId}/inventory")
public class InventoryController {

    private final InventoryService inventoryService;
    private final ShopAccessService shopAccess;

    @GetMapping
    public ApiResponse<SkuInventory> inventory(@PathVariable Long shopId, @PathVariable Long skuId) {
        requireShopSku(shopId, skuId);
        return ApiResponse.ok(inventoryService.getInventory(skuId));
    }

    @PostMapping("/adjust")
    public ApiResponse<SkuInventory> adjust(@PathVariable Long shopId, @PathVariable Long skuId,
                                            @RequestBody Map<String, Object> body) {
        requireShopSku(shopId, skuId);
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:inventory:manage");
        String changeType = body.get("changeType") == null ? null : body.get("changeType").toString();
        if (body.get("quantity") == null) {
            throw new BusinessException("调整数量不能为空");
        }
        int quantity;
        try {
            quantity = Integer.parseInt(body.get("quantity").toString());
        } catch (NumberFormatException e) {
            throw new BusinessException("调整数量必须为整数");
        }
        String remark = body.get("remark") == null ? null : body.get("remark").toString();
        return ApiResponse.ok(inventoryService.adjustStock(skuId, changeType, quantity, remark,
                AuthContext.currentUserId()));
    }

    @GetMapping("/flows")
    public ApiResponse<List<InventoryFlow>> flows(@PathVariable Long shopId, @PathVariable Long skuId,
                                                  @RequestParam(required = false) String type,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        requireShopSku(shopId, skuId);
        return ApiResponse.ok(inventoryService.listFlows(skuId, type, page, size));
    }

    private void requireShopSku(Long shopId, Long skuId) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:inventory:manage");
        ProductSpu spu = inventoryService.requireSpuOfSku(skuId);
        if (spu == null || !spu.getShopId().equals(shopId)) {
            throw new BusinessException("SKU 不存在或不属于当前店铺");
        }
    }
}