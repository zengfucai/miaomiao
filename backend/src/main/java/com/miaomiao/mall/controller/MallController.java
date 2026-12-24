package com.miaomiao.mall.controller;

import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.service.CatalogService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.config.PlatformConfigService;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.service.ProductService;
import com.miaomiao.security.PublicApi;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.mall.service.MallPersonalService;
import com.miaomiao.shop.mapper.ShopMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mall")
public class MallController {

    private final JdbcTemplate jdbcTemplate;
    private final CatalogService catalogService;
    private final ProductService productService;
    private final ShopMapper shopMapper;
    private final MallPersonalService personalService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final PlatformConfigService platformConfigService;
    private static final String HOME_CACHE_KEY = "mall:home:v1";
    private static final Set<String> BANNER_LINKS = Set.of(
            "/", "/products", "/products?sort=sales", "/products?sort=new",
            "/coupons", "/wallet", "/orders", "/aftersales", "/account");

    /** 前后端共用的运营阈值；只暴露业务阈值，不暴露内部配置 */
    @PublicApi
    @GetMapping("/platform-config")
    public ApiResponse<Map<String, Object>> platformConfig() {
        return ApiResponse.ok(platformConfigService.publicThresholds());
    }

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
        result.put("bannerCards", parseBannerCards(cfg.getOrDefault("home.banners", "[]")));
        // 首页热搜优先使用后台「首页装修」配置的词；未配置时才回退到搜索热度推荐。
        List<String> hotKeywords = new ArrayList<>();
        String configuredHot = cfg.getOrDefault("search.hot_keywords", "");
        if (configuredHot != null && !configuredHot.isBlank()) {
            for (String word : configuredHot.split("[,，]")) {
                String w = word.trim();
                if (!w.isEmpty() && !hotKeywords.contains(w)) hotKeywords.add(w);
            }
        }
        if (hotKeywords.isEmpty()) {
            hotKeywords = personalService.hotKeywords(12).stream()
                    .map(m -> String.valueOf(m.get("keyword"))).toList();
        }
        result.put("hotKeywords", hotKeywords);

        List<ProductCategory> categories = catalogService.publicCategoryTree();
        result.put("categories", categories);
        List<ProductSpu> hotProducts = productService.publicList(null, null, null, null, null, "sales", 1, 8).getList();
        Set<Long> hotIds = new HashSet<>();
        for (ProductSpu p : hotProducts) hotIds.add(p.getId());
        // 新品尝鲜按上架时间排序，并排除已出现在热销区的商品，避免两个区块大量重复
        List<ProductSpu> newProducts = productService.publicList(null, null, null, null, null, "new", 1, 24).getList()
                .stream().filter(p -> !hotIds.contains(p.getId())).limit(8).toList();
        result.put("hotProducts", hotProducts);
        result.put("newProducts", newProducts);
        result.put("shops", listOpenShops(8));
        // 后台配置的进行中活动，首页必须有对应入口；没有进行中活动则不展示假“活动进行中”
        result.put("activities", jdbcTemplate.queryForList("""
                SELECT id, title, type, shop_id AS shopId, start_at AS startAt, end_at AS endAt
                FROM marketing_activity
                WHERE status = 'ACTIVE' AND start_at <= NOW() AND end_at >= NOW()
                ORDER BY id DESC LIMIT 6
                """));
        result.put("totalOnSale", productService.publicList(null, null, null, null, null, "new", 1, 1).getTotal());
        return ApiResponse.ok(result);
    }

    @PublicApi
    @GetMapping("/search/suggest")
    public ApiResponse<Map<String, Object>> searchSuggest(@RequestParam(required = false) String keyword,
                                                           @RequestParam(defaultValue = "8") int limit) {
        return ApiResponse.ok(personalService.searchSuggest(keyword, limit));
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
        info.put("salesCount", jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(sales_count),0) FROM product_spu WHERE shop_id = ? AND status = 'ON_SALE'", Long.class, shopId));
        info.put("rating", jdbcTemplate.queryForObject(
                "SELECT ROUND(AVG(rating),1) FROM product_review WHERE shop_id = ?", BigDecimal.class, shopId));
        info.put("followers", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_shop_follow WHERE shop_id = ?", Long.class, shopId));
        result.put("shop", info);
        PageResult<ProductSpu> hot = productService.publicList(null, shopId, null, null, null, "sales", 1, 4);
        result.put("hotProducts", hot.getList());
        return ApiResponse.ok(result);
    }

    private List<Map<String, Object>> listOpenShops(int limit) {
        String sql = """
                SELECT s.id, s.shop_name, s.logo_url, s.banner_url, s.announcement, s.description, s.shop_type,
                       s.created_at,
                       (SELECT COUNT(*) FROM product_spu p WHERE p.shop_id = s.id AND p.status = 'ON_SALE') AS product_count,
                       COALESCE((SELECT SUM(p.sales_count) FROM product_spu p WHERE p.shop_id = s.id AND p.status = 'ON_SALE'), 0) AS sales_count,
                       (SELECT ROUND(AVG(r.rating), 1) FROM product_review r WHERE r.shop_id = s.id) AS rating
                FROM shop s
                WHERE s.status = 'OPEN' AND EXISTS (SELECT 1 FROM product_spu p WHERE p.shop_id = s.id AND p.status = 'ON_SALE')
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
            m.put("salesCount", rs.getLong("sales_count"));
            m.put("rating", rs.getObject("rating"));
            return m;
        }, limit);
    }

    /** 运营装修：只下发站内可跳转的 Banner，异常链接回退到全部商品，避免 404 */
    private List<Map<String, Object>> parseBannerCards(String raw) {
        List<Map<String, Object>> cards = new ArrayList<>();
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(raw, new TypeReference<>() {});
            for (Map<String, Object> item : parsed) {
                String title = item.get("title") == null ? "" : String.valueOf(item.get("title")).trim();
                if (title.isEmpty()) continue;
                if (cards.size() >= 6) break;
                Map<String, Object> card = new LinkedHashMap<>();
                card.put("title", title.length() > 30 ? title.substring(0, 30) : title);
                String subtitle = item.get("subtitle") == null ? "" : String.valueOf(item.get("subtitle")).trim();
                card.put("subtitle", subtitle.length() > 60 ? subtitle.substring(0, 60) : subtitle);
                String link = item.get("link") == null ? "/products" : String.valueOf(item.get("link")).trim();
                if (!BANNER_LINKS.contains(link)) link = "/products";
                card.put("link", link);
                String color = item.get("color") == null ? "#ff7a45" : String.valueOf(item.get("color")).trim();
                card.put("color", color.matches("^#[0-9a-fA-F]{6}$") ? color : "#ff7a45");
                cards.add(card);
            }
        } catch (Exception ignored) {
            return List.of();
        }
        return cards;
    }

    private Map<String, String> loadConfig() {
        Map<String, String> cfg = new HashMap<>();
        jdbcTemplate.query("SELECT config_key, config_value FROM system_config", rs -> {
            cfg.put(rs.getString("config_key"), rs.getString("config_value"));
        });
        return cfg;
    }
}