package com.miaomiao.cardkey.controller;

import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/shops/{shopId}/products/{spuId}/skus/{skuId}/cards")
public class CardKeyController {

    private final CardKeyService cardKeyService;
    private final ShopAccessService shopAccess;
    private final ProductMapper productMapper;

    @GetMapping
    public ApiResponse<Map<String, Object>> list(@PathVariable Long shopId, @PathVariable Long spuId,
                                                 @PathVariable Long skuId,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @RequestParam(defaultValue = "false") boolean reveal) {
        requireShopSpu(shopId, spuId);
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        Map<String, Object> result = cardKeyService.listCards(spuId, skuId, status, page, size);
        if (!reveal && result.get("list") instanceof List<?> rows) {
            for (Object o : rows) {
                if (o instanceof com.miaomiao.cardkey.entity.CardKey card && card.getCardContent() != null) {
                    card.setCardContent(mask(card.getCardContent()));
                }
            }
        }
        return ApiResponse.ok(result);
    }

    private String mask(String content) {
        if (content.length() <= 6) return "******";
        return content.substring(0, 3) + "******" + content.substring(content.length() - 3);
    }

    @PostMapping("/import")
    public ApiResponse<Map<String, Object>> importCards(@PathVariable Long shopId, @PathVariable Long spuId,
                                                        @PathVariable Long skuId,
                                                        @RequestBody Map<String, Object> body) {
        requireShopSpu(shopId, spuId);
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        List<String> lines = new ArrayList<>();
        Object raw = body.get("cards");
        if (raw instanceof String text) {
            for (String line : text.split("\\r?\\n")) {
                if (!line.isBlank()) {
                    lines.add(line);
                }
            }
        } else if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) {
                    lines.add(o.toString());
                }
            }
        } else {
            throw new BusinessException("请提供 cards（多行文本或数组）");
        }
        return ApiResponse.ok(cardKeyService.importCards(AuthContext.currentUserId(), spuId, skuId, lines));
    }

    @PostMapping("/{cardId}/void")
    public ApiResponse<Void> voidCard(@PathVariable Long shopId, @PathVariable Long spuId,
                                      @PathVariable Long skuId, @PathVariable Long cardId) {
        requireShopSpu(shopId, spuId);
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        cardKeyService.voidCard(spuId, skuId, cardId);
        return ApiResponse.ok();
    }

    private void requireShopSpu(Long shopId, Long spuId) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null || !spu.getShopId().equals(shopId)) {
            throw new BusinessException("商品不存在或不属于当前店铺");
        }
    }
}