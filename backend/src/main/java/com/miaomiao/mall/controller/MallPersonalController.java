package com.miaomiao.mall.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.mall.service.MallPersonalService;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.PublicApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class MallPersonalController {

    private final MallPersonalService personalService;

    // ---------- 收藏 ----------

    @GetMapping("/favorites")
    public ApiResponse<PageResult<ProductSpu>> favorites(@RequestParam(defaultValue = "1") int page,
                                                         @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(personalService.listFavorites(AuthContext.currentUserId(), page, size));
    }

    @GetMapping("/favorites/check/{spuId}")
    public ApiResponse<Map<String, Object>> favoriteState(@PathVariable Long spuId) {
        return ApiResponse.ok(personalService.favoriteState(AuthContext.currentUserId(), spuId));
    }

    @PostMapping("/favorites/{spuId}")
    public ApiResponse<Map<String, Object>> favorite(@PathVariable Long spuId) {
        return ApiResponse.ok(personalService.favorite(AuthContext.currentUserId(), spuId));
    }

    @DeleteMapping("/favorites/{spuId}")
    public ApiResponse<Map<String, Object>> unfavorite(@PathVariable Long spuId) {
        return ApiResponse.ok(personalService.unfavorite(AuthContext.currentUserId(), spuId));
    }

    // ---------- 店铺关注 ----------

    @GetMapping("/shops/{shopId}/follow")
    public ApiResponse<Map<String, Object>> shopFollowState(@PathVariable Long shopId) {
        return ApiResponse.ok(personalService.shopFollowState(AuthContext.currentUserId(), shopId));
    }

    @PostMapping("/shops/{shopId}/follow")
    public ApiResponse<Map<String, Object>> followShop(@PathVariable Long shopId) {
        return ApiResponse.ok(personalService.followShop(AuthContext.currentUserId(), shopId));
    }

    @DeleteMapping("/shops/{shopId}/follow")
    public ApiResponse<Map<String, Object>> unfollowShop(@PathVariable Long shopId) {
        return ApiResponse.ok(personalService.unfollowShop(AuthContext.currentUserId(), shopId));
    }


    // ---------- 浏览历史 ----------

    @PostMapping("/history/{spuId}")
    public ApiResponse<Void> recordHistory(@PathVariable Long spuId) {
        personalService.recordHistory(AuthContext.currentUserId(), spuId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/history")
    public ApiResponse<PageResult<ProductSpu>> history(@RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "12") int size) {
        return ApiResponse.ok(personalService.listHistory(AuthContext.currentUserId(), page, size));
    }

    @DeleteMapping("/history")
    public ApiResponse<Void> clearHistory() {
        personalService.clearHistory(AuthContext.currentUserId());
        return ApiResponse.ok(null);
    }

    // ---------- 搜索词 ----------

    @PublicApi
    @PostMapping("/search/log")
    public ApiResponse<Void> logSearch(@RequestBody(required = false) Map<String, String> body,
                                       HttpServletRequest request) {
        String keyword = body == null ? null : body.get("keyword");
        Long userId = null;
        HttpSession session = request.getSession(false);
        Object uidObj = session == null ? null : session.getAttribute("userId");
        if (uidObj != null) {
            try {
                userId = Long.valueOf(uidObj.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        personalService.logSearch(keyword, userId);
        return ApiResponse.ok(null);
    }

    @PublicApi
    @GetMapping("/search/hot")
    public ApiResponse<List<Map<String, Object>>> hotKeywords(@RequestParam(defaultValue = "8") int limit) {
        return ApiResponse.ok(personalService.hotKeywords(limit));
    }

    @GetMapping("/search/history")
    public ApiResponse<List<Map<String, Object>>> searchHistory() {
        return ApiResponse.ok(personalService.searchHistory(AuthContext.currentUserId()));
    }

    @DeleteMapping("/search/history")
    public ApiResponse<Void> clearSearchHistory() {
        personalService.clearSearchHistory(AuthContext.currentUserId());
        return ApiResponse.ok(null);
    }
}