package com.miaomiao.mall.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.product.entity.ProductSpu;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class MallPersonalService {

    private static final BeanPropertyRowMapper<ProductSpu> SPU_MAPPER = BeanPropertyRowMapper.newInstance(ProductSpu.class);

    private final JdbcTemplate jdbcTemplate;

    // ---------------- 收藏 ----------------

    @Transactional
    public Map<String, Object> favorite(Long userId, Long spuId) {
        requireOnSaleSpu(spuId);
        jdbcTemplate.update("INSERT IGNORE INTO user_favorite(user_id, spu_id) VALUES(?, ?)", userId, spuId);
        return Map.of("favorited", true, "favoriteCount", favoriteCount(spuId));
    }

    @Transactional
    public Map<String, Object> unfavorite(Long userId, Long spuId) {
        jdbcTemplate.update("DELETE FROM user_favorite WHERE user_id = ? AND spu_id = ?", userId, spuId);
        return Map.of("favorited", false, "favoriteCount", favoriteCount(spuId));
    }

    public Map<String, Object> favoriteState(Long userId, Long spuId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_favorite WHERE user_id = ? AND spu_id = ?", Long.class, userId, spuId);
        return Map.of("favorited", n != null && n > 0, "favoriteCount", favoriteCount(spuId));
    }

    public long favoriteCount(Long spuId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_favorite WHERE spu_id = ?", Long.class, spuId);
        return n == null ? 0 : n;
    }

    public PageResult<ProductSpu> listFavorites(Long userId, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        Long total = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM user_favorite f
                JOIN product_spu s ON s.id = f.spu_id
                WHERE f.user_id = ? AND s.status = 'ON_SALE'
                """, Long.class, userId);
        List<ProductSpu> list = jdbcTemplate.query("""
                SELECT s.*, sh.shop_name AS shop_name
                FROM user_favorite f
                JOIN product_spu s ON s.id = f.spu_id
                LEFT JOIN shop sh ON sh.id = s.shop_id
                WHERE f.user_id = ? AND s.status = 'ON_SALE'
                ORDER BY f.created_at DESC, f.id DESC
                LIMIT ?, ?
                """, SPU_MAPPER, userId, (p - 1) * s, s);
        attachPriceRange(list);
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    // ---------------- 浏览历史 ----------------

    @Transactional
    public void recordHistory(Long userId, Long spuId) {
        if (userId == null || spuId == null) return;
        requireOnSaleSpu(spuId);
        jdbcTemplate.update("""
                INSERT INTO user_browse_history(user_id, spu_id, viewed_at)
                VALUES(?, ?, NOW())
                ON DUPLICATE KEY UPDATE viewed_at = NOW()
                """, userId, spuId);
        // 每个用户最多保留最近 200 条足迹
        jdbcTemplate.update("""
                DELETE FROM user_browse_history
                WHERE user_id = ? AND id NOT IN (
                    SELECT id FROM (
                        SELECT id FROM user_browse_history WHERE user_id = ? ORDER BY viewed_at DESC, id DESC LIMIT 200
                    ) t
                )
                """, userId, userId);
    }

    public PageResult<ProductSpu> listHistory(Long userId, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        Long total = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM user_browse_history h
                JOIN product_spu s ON s.id = h.spu_id
                WHERE h.user_id = ? AND s.status = 'ON_SALE'
                """, Long.class, userId);
        List<ProductSpu> list = jdbcTemplate.query("""
                SELECT s.*, sh.shop_name AS shop_name, h.viewed_at AS viewed_at
                FROM user_browse_history h
                JOIN product_spu s ON s.id = h.spu_id
                LEFT JOIN shop sh ON sh.id = s.shop_id
                WHERE h.user_id = ? AND s.status = 'ON_SALE'
                ORDER BY h.viewed_at DESC, h.id DESC
                LIMIT ?, ?
                """, SPU_MAPPER, userId, (p - 1) * s, s);
        attachPriceRange(list);
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    @Transactional
    public void clearHistory(Long userId) {
        jdbcTemplate.update("DELETE FROM user_browse_history WHERE user_id = ?", userId);
    }

    // ---------------- 店铺关注 ----------------

    @Transactional
    public Map<String, Object> followShop(Long userId, Long shopId) {
        requireOpenShop(shopId);
        jdbcTemplate.update("INSERT IGNORE INTO user_shop_follow(user_id, shop_id) VALUES(?, ?)", userId, shopId);
        return shopFollowState(userId, shopId);
    }

    @Transactional
    public Map<String, Object> unfollowShop(Long userId, Long shopId) {
        jdbcTemplate.update("DELETE FROM user_shop_follow WHERE user_id = ? AND shop_id = ?", userId, shopId);
        return shopFollowState(userId, shopId);
    }

    public Map<String, Object> shopFollowState(Long userId, Long shopId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_shop_follow WHERE user_id = ? AND shop_id = ?", Long.class, userId, shopId);
        return Map.of("following", n != null && n > 0, "followers", shopFollowerCount(shopId));
    }

    public long shopFollowerCount(Long shopId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_shop_follow WHERE shop_id = ?", Long.class, shopId);
        return n == null ? 0 : n;
    }

    private void requireOpenShop(Long shopId) {
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM shop WHERE id = ? AND status = 'OPEN'", Long.class, shopId);
        if (n == null || n == 0) throw new BusinessException(404, "店铺不存在或已暂停营业");
    }

    // ---------------- 搜索词 ----------------

    @Transactional
    public void logSearch(String rawKeyword, Long userId) {
        String keyword = normalizeKeyword(rawKeyword);
        if (keyword == null) return;
        jdbcTemplate.update("INSERT INTO search_keyword_log(keyword, user_id) VALUES(?, ?)", keyword, userId);
        // 控制日志规模，只保留最近 60 天
        jdbcTemplate.update("DELETE FROM search_keyword_log WHERE created_at < DATE_SUB(NOW(), INTERVAL 60 DAY)");
    }

    public List<Map<String, Object>> hotKeywords(int limit) {
        int n = Math.min(Math.max(limit, 1), 20);
        LinkedHashMap<String, Map<String, Object>> merged = new LinkedHashMap<>();
        // 后台配置的热门词优先
        List<String> configured = jdbcTemplate.queryForList(
                "SELECT config_value FROM system_config WHERE config_key = 'search.hot_keywords'", String.class);
        if (!configured.isEmpty() && configured.get(0) != null) {
            for (String s : configured.get(0).split(",")) {
                String kw = normalizeKeyword(s);
                if (kw != null && isValidHotKeyword(kw)) addHot(merged, kw, 0L);
            }
        }
        // 真实搜索量补充，只保留有在售且有库存商品匹配的词，过滤脚本/通配符等测试词
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT keyword, COUNT(*) AS count
                FROM search_keyword_log
                WHERE created_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)
                GROUP BY keyword
                HAVING COUNT(*) >= 3
                ORDER BY count DESC, MAX(created_at) DESC
                LIMIT 100
                """);
        for (Map<String, Object> row : rows) {
            String kw = normalizeKeyword(String.valueOf(row.get("keyword")));
            if (kw != null && isValidHotKeyword(kw)) {
                addHot(merged, kw, ((Number) row.getOrDefault("count", 0)).longValue());
                if (merged.size() >= n) break;
            }
        }
        return new ArrayList<>(merged.values()).stream().limit(n).toList();
    }

    private void addHot(Map<String, Map<String, Object>> merged, String keyword, long count) {
        if (merged.containsKey(keyword)) return;
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("keyword", keyword);
        item.put("count", count);
        merged.put(keyword, item);
    }

    /** 过滤明显非法测试词，并只保留能匹配到在售且有库存商品的关键词 */
    private boolean isValidHotKeyword(String keyword) {
        if (keyword == null || keyword.length() < 1 || keyword.length() > 30) return false;
        if (!keyword.matches("[\\p{IsHan}A-Za-z0-9 ]+")) return false;
        String lower = keyword.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("测试") || lower.contains("复测") || lower.contains("冒烟")
                || lower.contains("验收") || lower.contains("test") || lower.contains("demo")) {
            return false;
        }
        try {
            Integer cnt = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM product_spu s
                    JOIN product_sku k ON k.spu_id = s.id AND k.status = 'ACTIVE'
                    JOIN sku_inventory i ON i.sku_id = k.id
                    WHERE s.status = 'ON_SALE' AND i.available > 0
                      AND s.name LIKE CONCAT('%', ?, '%')
                    """, Integer.class, keyword);
            return cnt != null && cnt > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public List<Map<String, Object>> searchHistory(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT keyword, MAX(created_at) AS usedAt, COUNT(*) AS count
                FROM search_keyword_log
                WHERE user_id = ?
                GROUP BY keyword
                ORDER BY usedAt DESC
                LIMIT 12
                """, userId);
    }

    @Transactional
    public void clearSearchHistory(Long userId) {
        jdbcTemplate.update("DELETE FROM search_keyword_log WHERE user_id = ?", userId);
    }

    /** 搜索联想：商品 / 店铺 / 品牌 / 热搜，并在无结果时给出一个近似纠错词 */
    public Map<String, Object> searchSuggest(String rawKeyword, int limit) {
        String kw = normalizeKeyword(rawKeyword);
        int max = Math.min(Math.max(limit, 1), 12);
        LinkedHashMap<String, Map<String, Object>> merged = new LinkedHashMap<>();

        if (kw != null && !kw.isEmpty()) {
            addSuggestRows(merged, "商品", jdbcTemplate.queryForList("""
                    SELECT s.id AS target_id, s.name AS text
                    FROM product_spu s
                    JOIN shop sh ON sh.id = s.shop_id AND sh.status = 'OPEN'
                    WHERE s.status = 'ON_SALE'
                      AND (s.name LIKE CONCAT('%', ?, '%')
                           OR s.subtitle LIKE CONCAT('%', ?, '%')
                           OR sh.shop_name LIKE CONCAT('%', ?, '%')
                           OR EXISTS (SELECT 1 FROM product_brand b WHERE b.id = s.brand_id
                                      AND b.name LIKE CONCAT('%', ?, '%')))
                    ORDER BY s.sales_count DESC, s.id DESC
                    LIMIT ?
                    """, kw, kw, kw, kw, max), max);
            addSuggestRows(merged, "店铺", jdbcTemplate.queryForList("""
                    SELECT id AS target_id, shop_name AS text
                    FROM shop
                    WHERE status = 'OPEN' AND shop_name LIKE CONCAT('%', ?, '%')
                    ORDER BY (shop_type = 'SELF') DESC, id ASC
                    LIMIT ?
                    """, kw, max), max);
            addSuggestRows(merged, "品牌", jdbcTemplate.queryForList("""
                    SELECT id AS target_id, name AS text
                    FROM product_brand
                    WHERE status = 'ACTIVE' AND name LIKE CONCAT('%', ?, '%')
                    ORDER BY id ASC
                    LIMIT ?
                    """, kw, max), max);

            for (Map<String, Object> hot : hotKeywords(20)) {
                if (merged.size() >= max) break;
                String word = normalizeKeyword(String.valueOf(hot.get("keyword")));
                if (word != null && word.contains(kw) && !containsSuggest(merged, word)) {
                    addSuggest(merged, word, "热搜", null);
                }
            }
        }

        String corrected = null;
        if (kw != null && kw.length() >= 2 && merged.isEmpty()) {
            corrected = correctKeyword(kw);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("keyword", kw == null ? "" : kw);
        result.put("suggestions", new ArrayList<>(merged.values()));
        result.put("corrected", corrected);
        return result;
    }

    private void addSuggestRows(Map<String, Map<String, Object>> merged, String type,
                                List<Map<String, Object>> rows, int max) {
        for (Map<String, Object> row : rows) {
            if (merged.size() >= max) return;
            String text = normalizeKeyword(String.valueOf(row.get("text")));
            if (text == null) continue;
            addSuggest(merged, text, type, row.get("target_id"));
        }
    }

    private boolean containsSuggest(Map<String, Map<String, Object>> merged, String text) {
        return merged.keySet().stream().anyMatch(k -> k.equalsIgnoreCase(text));
    }

    private void addSuggest(Map<String, Map<String, Object>> merged, String text, String type, Object targetId) {
        if (containsSuggest(merged, text)) return;
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("text", text);
        item.put("type", type);
        item.put("targetId", targetId);
        merged.put(text, item);
    }

    private String correctKeyword(String kw) {
        List<String> candidates = new ArrayList<>();
        candidates.addAll(jdbcTemplate.queryForList(
                "SELECT name FROM product_spu WHERE status = 'ON_SALE' ORDER BY sales_count DESC LIMIT 200", String.class));
        candidates.addAll(jdbcTemplate.queryForList(
                "SELECT shop_name FROM shop WHERE status = 'OPEN' LIMIT 100", String.class));
        candidates.addAll(jdbcTemplate.queryForList(
                "SELECT name FROM product_brand WHERE status = 'ACTIVE' LIMIT 100", String.class));
        for (Map<String, Object> hot : hotKeywords(20)) {
            String word = normalizeKeyword(String.valueOf(hot.get("keyword")));
            if (word != null) candidates.add(word);
        }
        int threshold = kw.length() >= 5 ? 2 : 1;
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        List<String> expanded = new ArrayList<>();
        for (String candidate : candidates) addCandidate(expanded, candidate);
        for (String candidate : expanded) {
            String text = normalizeKeyword(candidate);
            if (text == null || text.equalsIgnoreCase(kw)) continue;
            if (Math.abs(text.length() - kw.length()) > threshold) continue;
            int d = levenshtein(kw.toLowerCase(Locale.ROOT), text.toLowerCase(Locale.ROOT));
            if (d > 0 && d <= threshold && d < bestDistance) {
                best = text;
                bestDistance = d;
            }
        }
        return best;
    }

    private void addCandidate(List<String> out, String raw) {
        String text = normalizeKeyword(raw);
        if (text == null) return;
        out.add(text);
        for (String part : text.split("[\\s·\\-—/（）()]+")) {
            String token = normalizeKeyword(part);
            if (token != null && token.length() >= 2 && !token.equals(text)) out.add(token);
        }
    }

    private int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = curr;
            curr = t;
        }
        return prev[b.length()];
    }

    private String normalizeKeyword(String raw) {
        if (raw == null) return null;
        String keyword = raw.trim().replaceAll("\\s+", " ");
        if (keyword.isEmpty()) return null;
        return keyword.length() > 50 ? keyword.substring(0, 50) : keyword;
    }

    private void requireOnSaleSpu(Long spuId) {
        if (spuId == null) throw new BusinessException("商品不存在");
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_spu WHERE id = ? AND status = 'ON_SALE'", Long.class, spuId);
        if (n == null || n == 0) throw new BusinessException(404, "商品不存在或已下架");
    }

    private void attachPriceRange(List<ProductSpu> list) {
        for (ProductSpu spu : list) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT MIN(price) AS minPrice, MAX(price) AS maxPrice
                    FROM product_sku WHERE spu_id = ? AND status = 'ACTIVE'
                    """, spu.getId());
            if (!rows.isEmpty()) {
                Object min = rows.get(0).get("minPrice");
                Object max = rows.get(0).get("maxPrice");
                if (min instanceof Number n) spu.setMinPrice(new java.math.BigDecimal(n.toString()));
                if (max instanceof Number n) spu.setMaxPrice(new java.math.BigDecimal(n.toString()));
            }
        }
    }
}