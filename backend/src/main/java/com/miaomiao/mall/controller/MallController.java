package com.miaomiao.mall.controller;

import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.service.CatalogService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.PublicApi;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mall")
public class MallController {

    private final JdbcTemplate jdbcTemplate;
    private final CatalogService catalogService;
    private final ProductService productService;
    private final ShopMapper shopMapper;

    @PublicApi
    @GetMapping("/home")
    public ApiResponse<Map<String, Object>> home() {
        Map<String, String> cfg = loadConfig();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("siteName", cfg.getOrDefault("site.name", "喵喵购物"));
        result.put("siteNameEn", cfg.getOrDefault("site.name_en", "MiaoMiao Shopping"));
        result.put("bannerTitle", cfg.getOrDefault("home.banner_title", "好物与好店，都在喵喵购物"));
        result.put("bannerSubtitle", cfg.getOrDefault("home.banner_subtitle", ""));
        result.put("notice", cfg.getOrDefault("home.notice", ""));
        String hotKeywordsRaw = cfg.getOrDefault("search.hot_keywords", "");
        List<String> configuredHot = Arrays.stream(hotKeywordsRaw.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).limit(12).toList();
        LinkedHashSet<String> mergedHot = new LinkedHashSet<>();
        try {
            List<String> actualHot = jdbcTemplate.queryForList("""
                    SELECT keyword FROM search_keyword_log
                    WHERE created_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)
                    GROUP BY keyword ORDER BY COUNT(*) DESC, MAX(created_at) DESC LIMIT 8
                    """, String.class);
            mergedHot.addAll(actualHot);
        } catch (Exception ignored) {
        }
        mergedHot.addAll(configuredHot);
        result.put("hotKeywords", mergedHot.stream().limit(12).toList());

        List<ProductCategory> categories = catalogService.categoryTree(true);
        result.put("categories", categories);
        result.put("hotProducts", productService.publicList(null, null, null, null, null, "sales", 1, 8).getList());
        result.put("newProducts", productService.publicList(null, null, null, null, null, "new", 1, 8).getList());
        result.put("shops", listOpenShops(8));
        result.put("totalOnSale", productService.publicList(null, null, null, null, null, "new", 1, 1).getTotal());
        return ApiResponse.ok(result);
    }

    @PublicApi
    @GetMapping("/shops")
    public ApiResponse<List<Map<String, Object>>> shops() {
        return ApiResponse.ok(listOpenShops(50));
    }

    @PublicApi
    @GetMapping("/shops/{shopId}")
    public ApiResponse<Map<String, Object>> shopDetail(@PathVariable Long shopId) {
        Shop shop = shopMapper.findById(shopId);
        if (shop == null || !"OPEN".equals(shop.getStatus())) {
            throw new BusinessException(404, "店铺不存在或已暂停营业");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", shop.getId());
        info.put("shopName", shop.getShopName());
        info.put("logoUrl", shop.getLogoUrl());
        info.put("bannerUrl", shop.getBannerUrl());
        info.put("announcement", shop.getAnnouncement());
        info.put("description", shop.getDescription());
        info.put("shopType", shop.getShopType());
        info.put("merchantName", shop.getMerchantName());
        info.put("createdAt", shop.getCreatedAt());
        Long cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_spu WHERE shop_id = ? AND status = 'ON_SALE'", Long.class, shopId);
        info.put("productCount", cnt == null ? 0 : cnt);
        result.put("shop", info);
        PageResult<ProductSpu> hot = productService.publicList(null, shopId, null, null, null, "sales", 1, 4);
        result.put("hotProducts", hot.getList());
        return ApiResponse.ok(result);
    }

    private List<Map<String, Object>> listOpenShops(int limit) {
        String sql = """
                SELECT s.id, s.shop_name, s.logo_url, s.banner_url, s.announcement, s.description, s.shop_type,
                       s.created_at,
                       (SELECT COUNT(*) FROM product_spu p WHERE p.shop_id = s.id AND p.status = 'ON_SALE') AS product_count
                FROM shop s
                WHERE s.status = 'OPEN'
                ORDER BY (s.shop_type = 'SELF') DESC, product_count DESC, s.id ASC
                LIMIT ?
                """;
        return jdbcTemplate.query(sql, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("shopName", rs.getString("shop_name"));
            m.put("logoUrl", rs.getString("logo_url"));
            m.put("bannerUrl", rs.getString("banner_url"));
            m.put("announcement", rs.getString("announcement"));
            m.put("description", rs.getString("description"));
            m.put("shopType", rs.getString("shop_type"));
            m.put("createdAt", rs.getTimestamp("created_at"));
            m.put("productCount", rs.getLong("product_count"));
            return m;
        }, limit);
    }

    private Map<String, String> loadConfig() {
        Map<String, String> cfg = new HashMap<>();
        jdbcTemplate.query("SELECT config_key, config_value FROM system_config", rs -> {
            cfg.put(rs.getString("config_key"), rs.getString("config_value"));
        });
        return cfg;
    }
}