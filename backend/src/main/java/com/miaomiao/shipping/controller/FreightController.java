package com.miaomiao.shipping.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.PublicApi;
import com.miaomiao.shop.service.ShopAccessService;
import com.miaomiao.shipping.dto.FreightTemplateRequest;
import com.miaomiao.shipping.entity.FreightTemplate;
import com.miaomiao.shipping.service.FreightService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class FreightController {

    private final FreightService freightService;
    private final ShopAccessService shopAccess;

    @GetMapping("/api/shops/{shopId}/freight-templates")
    public ApiResponse<List<FreightTemplate>> list(@PathVariable Long shopId) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        return ApiResponse.ok(freightService.listTemplates(AuthContext.currentUserId(), shopId));
    }

    @GetMapping("/api/shops/{shopId}/freight-templates/{id}")
    public ApiResponse<FreightTemplate> detail(@PathVariable Long shopId, @PathVariable Long id) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        return ApiResponse.ok(freightService.getTemplate(AuthContext.currentUserId(), shopId, id));
    }

    @PostMapping("/api/shops/{shopId}/freight-templates")
    public ApiResponse<FreightTemplate> create(@PathVariable Long shopId,
                                               @Valid @RequestBody FreightTemplateRequest req) {
        return ApiResponse.ok(freightService.createTemplate(AuthContext.currentUserId(), shopId, req));
    }

    @PutMapping("/api/shops/{shopId}/freight-templates/{id}")
    public ApiResponse<FreightTemplate> update(@PathVariable Long shopId, @PathVariable Long id,
                                               @Valid @RequestBody FreightTemplateRequest req) {
        return ApiResponse.ok(freightService.updateTemplate(AuthContext.currentUserId(), shopId, id, req));
    }

    @DeleteMapping("/api/shops/{shopId}/freight-templates/{id}")
    public ApiResponse<Void> disable(@PathVariable Long shopId, @PathVariable Long id) {
        freightService.disableTemplate(AuthContext.currentUserId(), shopId, id);
        return ApiResponse.ok();
    }

    /** 运费试算（公开） */
    @PublicApi
    @PostMapping("/api/freight/calculate")
    public ApiResponse<Map<String, Object>> calculate(@RequestBody Map<String, Object> body) {
        Long templateId = Long.valueOf(body.get("templateId").toString());
        String regionCode = body.get("regionCode") == null ? null : body.get("regionCode").toString();
        int pieces = body.get("pieces") == null ? 1 : Integer.parseInt(body.get("pieces").toString());
        int weightGrams = body.get("weightGrams") == null ? 0 : Integer.parseInt(body.get("weightGrams").toString());
        BigDecimal goodsAmount = body.get("goodsAmount") == null
                ? BigDecimal.ZERO : new BigDecimal(body.get("goodsAmount").toString());
        BigDecimal fee = freightService.calculate(templateId, regionCode, pieces, weightGrams, goodsAmount);
        return ApiResponse.ok(Map.of("freight", fee));
    }
}