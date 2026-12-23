package com.miaomiao.mall.controller;

import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.service.CatalogService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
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
    private static final String HOME_CACHE_KEY = "mall:home:v1";
    private static final Set<String> BANNER_LINKS = Set.of(
            "/", "/products", "/products?sort=sales", "/products?sort=new",
            "/coupons", "/wallet", "/orders", "/aftersales", "/account");

    @PublicApi
    @GetMapping("/home")
    public ApiResponse<Map<String, Object>> home() {
        // 首页聚合接口读取量大，Redis 缓存 30 秒，异常时自动回源数据库
        try {
            String cached = redisTemplate.opsForValue().get(HOME_CACHE_KEY);
            if (cached != null && !cached.isBlank()) {
                return ApiResponse.ok(objectMapper.readValue(cached, new TypeReference<Map<String, Object>>() {}));
            }
        } catch (Exception ignored) { /* 缓存不可用时降级直查 */ }
        Map<String, String> cfg = loadConfig();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("siteName", cfg.getOrDefault("site.name", "喵喵购物"));
        result.put("siteNameEn", cfg.getOrDefault("site.name_en", "MiaoMiao Shopping"));
        result.put("bannerTitle", cfg.getOrDefault("home.banner_title", "好物与好店，都在喵喵购物"));
        result.put("bannerSubtitle", cfg.getOrDefault("home.banner_subtitle", ""));
        result.put("notice", cfg.getOrDefault("home.notice", ""));
        result.put("bannerCards", parseBannerCards(cfg.getOrDefault("home.banners", "[]")));
        // 首页与商品列表页共用同一热搜数据源，只展示能匹配在售有库存商品的词
        List<String> hotKeywords = personalService.hotKeywords(12).stream()
                .map(m -> String.valueOf(m.get("keyword"))).toList();
        result.put("hotKeywords", hotKeywords);

        List<ProductCategory> categories = filterNonEmptyCategories(catalogService.categoryTree(true));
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
        result.put("totalOnSale", productService.publicList(null, null, null, null, null, "new", 1, 1).getTotal());
        try {
            redisTemplate.opsForValue().set(HOME_CACHE_KEY, objectMapper.writeValueAsString(result), Duration.ofSeconds(30));
        } catch (Exception ignored) { /* 缓存失败不影响首页返回 */ }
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

    private List<ProductCategory> filterNonEmptyCategories(List<ProductCategory> roots) {
        // 与商品列表/首页总数使用同一口径：在售 + 店铺营业中 + 至少一个启用 SKU
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT s.category_id AS category_id, COUNT(*) AS cnt
                FROM product_spu s
                JOIN shop sh ON sh.id = s.shop_id AND sh.status = 'OPEN'
                WHERE s.status = 'ON_SALE'
                  AND EXISTS (SELECT 1 FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE')
                GROUP BY s.category_id
                """);
        Map<Long, Long> direct = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("category_id");
            if (id != null) direct.put(((Number) id).longValue(), ((Number) row.get("cnt")).longValue());
        }
        List<ProductCategory> out = new ArrayList<>();
        if (roots == null) return out;
        for (ProductCategory root : roots) {
            ProductCategory decorated = decorateCategory(root, direct);
            if (decorated != null) out.add(decorated);
        }
        return out;
    }

    /** 递归统计分类子树在售数，并剪掉没有在售商品的空分类 */
    private ProductCategory decorateCategory(ProductCategory category, Map<Long, Long> direct) {
        long total = direct.getOrDefault(category.getId(), 0L);
        List<ProductCategory> children = new ArrayList<>();
        if (category.getChildren() != null) {
            for (ProductCategory child : category.getChildren()) {
                ProductCategory decorated = decorateCategory(child, direct);
                if (decorated != null) {
                    children.add(decorated);
                    total += decorated.getProductCount() == null ? 0 : decorated.getProductCount();
                }
            }
        }
        if (total <= 0) return null;
        category.setChildren(children);
        category.setProductCount(total);
        return category;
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