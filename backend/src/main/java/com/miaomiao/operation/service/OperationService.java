package com.miaomiao.operation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 阶段 7 运营一期：优惠券与下单分摊、商品评价、站内通知、营销活动、首页配置、运营统计。
 */
@Service
@RequiredArgsConstructor
public class OperationService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Set<String> HOME_KEYS = Set.of(
            "home.banner_title", "home.banner_subtitle", "home.notice", "home.banners",
            "search.hot_keywords", "home.featured_spu_ids");

    private final JdbcTemplate jdbcTemplate;
    private final ShopAccessService shopAccess;
    private final ShopMapper shopMapper;
    private final ObjectMapper objectMapper;
    private final RiskService riskService;
    private final StringRedisTemplate redisTemplate;
    private final com.miaomiao.chat.ws.ChatWebSocketHandler chatWebSocketHandler;

    private static final String HOME_CACHE_KEY = "mall:home:v1";

    public void verifyShopManage(Long userId, Long shopId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
    }

    // ================= 优惠券 =================

    @Transactional
    public Map<String, Object> createCouponTemplate(Long userId, Long shopIdOrNull, Map<String, Object> body) {
        boolean shopCoupon = shopIdOrNull != null;
        if (shopCoupon) shopAccess.requireShopPermission(userId, shopIdOrNull, "shop:setting:manage");
        if (body == null) throw new BusinessException("参数不能为空");
        String name = trim(body.get("name"));
        if (name == null || name.length() > 80) throw new BusinessException("请填写不超过 80 字的优惠券名称");
        BigDecimal amount = dec(body.get("amount"));
        if (amount == null || amount.signum() <= 0 || amount.compareTo(new BigDecimal("100000")) > 0) {
            throw new BusinessException("优惠金额必须大于 0 且不超过 100000");
        }
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal minAmount = dec(body.get("minAmount"));
        if (minAmount == null) minAmount = BigDecimal.ZERO;
        if (minAmount.signum() < 0) throw new BusinessException("使用门槛不能为负数");
        minAmount = minAmount.setScale(2, RoundingMode.HALF_UP);
        if (minAmount.compareTo(amount) < 0) throw new BusinessException("使用门槛不能低于优惠金额");
        int total = intVal(body.get("totalCount"), 100);
        int perUser = intVal(body.get("perUserLimit"), 1);
        if (total < 1 || total > 1000000) throw new BusinessException("发放总量需在 1~1000000 之间");
        if (perUser < 1 || perUser > 100) throw new BusinessException("每人限领需在 1~100 之间");
        LocalDateTime startAt = dt(body.get("startAt"), LocalDateTime.now());
        LocalDateTime endAt = dt(body.get("endAt"), LocalDateTime.now().plusDays(30));
        if (!endAt.isAfter(startAt)) throw new BusinessException("结束时间必须晚于开始时间");
        String desc = trim(body.get("description"));
        if (desc != null && desc.length() > 255) desc = desc.substring(0, 255);
        Long id = insertAndGetId("""
                INSERT INTO coupon_template(name, type, shop_id, amount, min_amount, total_count, claimed_count,
                                            per_user_limit, start_at, end_at, status, description, created_by)
                VALUES(?, ?, ?, ?, ?, ?, 0, ?, ?, ?, 'ACTIVE', ?, ?)
                """, name, shopCoupon ? "SHOP" : "PLATFORM", shopIdOrNull, amount, minAmount, total, perUser, startAt, endAt, desc, userId);
        return findTemplate(id);
    }

    /** 平台券与店铺券分列表管理：后台只列平台券，商家端只列本店店铺券 */
    public List<Map<String, Object>> listPlatformCouponTemplates() {
        return jdbcTemplate.queryForList("""
                SELECT ct.id, ct.name, ct.type, ct.shop_id AS shopId, '平台' AS shopName,
                       ct.amount, ct.min_amount AS minAmount, ct.total_count AS totalCount,
                       ct.claimed_count AS claimedCount, ct.per_user_limit AS perUserLimit,
                       ct.start_at AS startAt, ct.end_at AS endAt, ct.status, ct.description,
                       ct.created_at AS createdAt
                FROM coupon_template ct
                WHERE ct.shop_id IS NULL AND ct.type = 'PLATFORM'
                ORDER BY ct.id DESC
                """);
    }

    public List<Map<String, Object>> listCouponTemplates(Long shopId) {
        String sql = """
                SELECT ct.id, ct.name, ct.type, ct.shop_id AS shopId, COALESCE(s.shop_name, '平台') AS shopName,
                       ct.amount, ct.min_amount AS minAmount, ct.total_count AS totalCount,
                       ct.claimed_count AS claimedCount, ct.per_user_limit AS perUserLimit,
                       ct.start_at AS startAt, ct.end_at AS endAt, ct.status, ct.description,
                       ct.created_at AS createdAt
                FROM coupon_template ct LEFT JOIN shop s ON s.id = ct.shop_id
                """;
        if (shopId != null) {
            return jdbcTemplate.queryForList(sql + " WHERE ct.shop_id = ? ORDER BY ct.id DESC", shopId);
        }
        return jdbcTemplate.queryForList(sql + " ORDER BY ct.id DESC");
    }

    private Map<String, Object> findTemplate(Long id) {
        for (Map<String, Object> m : listCouponTemplates(null)) {
            if (id.equals(((Number) m.get("id")).longValue())) return m;
        }
        throw new BusinessException(404, "优惠券模板不存在");
    }

    public Map<String, Object> updateCouponStatus(Long userId, Long shopIdOrNull, Long id, String status) {
        if (shopIdOrNull != null) shopAccess.requireShopPermission(userId, shopIdOrNull, "shop:setting:manage");
        String st = status == null ? "" : status.trim().toUpperCase();
        if (!Set.of("ACTIVE", "PAUSED", "ENDED").contains(st)) throw new BusinessException("状态只能为 ACTIVE/PAUSED/ENDED");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT shop_id FROM coupon_template WHERE id = ?", id);
        if (rows.isEmpty()) throw new BusinessException(404, "优惠券模板不存在");
        Object ownerShop = rows.get(0).get("shop_id");
        if (shopIdOrNull != null && (ownerShop == null || ((Number) ownerShop).longValue() != shopIdOrNull)) {
            throw new BusinessException(403, "无权操作该优惠券");
        }
        jdbcTemplate.update("UPDATE coupon_template SET status = ? WHERE id = ?", st, id);
        return findTemplate(id);
    }

    public List<Map<String, Object>> availableCoupons(Long shopId) {
        LocalDateTime now = LocalDateTime.now();
        String sql = """
                SELECT ct.id, ct.name, ct.type, ct.shop_id AS shopId, COALESCE(s.shop_name, '平台') AS shopName,
                       ct.amount, ct.min_amount AS minAmount, ct.total_count AS totalCount,
                       ct.claimed_count AS claimedCount, (ct.total_count - ct.claimed_count) AS remaining,
                       ct.per_user_limit AS perUserLimit, ct.start_at AS startAt, ct.end_at AS endAt, ct.description
                FROM coupon_template ct LEFT JOIN shop s ON s.id = ct.shop_id
                WHERE ct.status = 'ACTIVE' AND ct.start_at <= ? AND ct.end_at >= ? AND ct.claimed_count < ct.total_count
                """;
        List<Object> args = new ArrayList<>(List.of(now, now));
        Long viewerId = currentUserIdOrNull();
        // 游客也要能看到新人券入口，领取时再要求登录并按首单资格校验
        boolean newcomer = viewerId == null || isNewUser(viewerId);
        sql += " AND (ct.type <> 'NEW_USER' OR ?) ";
        args.add(newcomer);
        if (shopId != null) { sql += " AND (ct.shop_id IS NULL OR ct.shop_id = ?) "; args.add(shopId); }
        sql += " ORDER BY CASE WHEN ct.type = 'NEW_USER' THEN 0 ELSE 1 END, ct.id DESC";
        List<Map<String, Object>> list = jdbcTemplate.queryForList(sql, args.toArray());
        for (Map<String, Object> row : list) row.put("newUserOnly", "NEW_USER".equals(String.valueOf(row.get("type"))));
        return list;
    }

    @Transactional
    public Map<String, Object> claimCoupon(Long userId, Long templateId) {
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM coupon_template WHERE id = ? FOR UPDATE", templateId);
        if (rows.isEmpty()) throw new BusinessException(404, "优惠券不存在");
        Map<String, Object> t = rows.get(0);
        if (!"ACTIVE".equals(String.valueOf(t.get("status")))) throw new BusinessException("优惠券已停用");
        if ("NEW_USER".equals(String.valueOf(t.get("type"))) && !isNewUser(userId)) {
            throw new BusinessException("新人专享券仅限首单前的新用户领取");
        }
        if (toLdt(t.get("start_at")).isAfter(now)
                || toLdt(t.get("end_at")).isBefore(now)) {
            throw new BusinessException("优惠券不在领取时间内");
        }
        Integer mine = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_coupon WHERE template_id = ? AND user_id = ?", Integer.class, templateId, userId);
        int perUser = ((Number) t.get("per_user_limit")).intValue();
        if (mine != null && mine >= perUser) throw new BusinessException("该优惠券每人限领 " + perUser + " 张");
        int updated = jdbcTemplate.update("UPDATE coupon_template SET claimed_count = claimed_count + 1 WHERE id = ? AND claimed_count < total_count", templateId);
        if (updated != 1) throw new BusinessException("优惠券已被领完");
        String couponNo = "UC" + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
        Long id = insertAndGetId(
                "INSERT INTO user_coupon(coupon_no, template_id, user_id, shop_id, status) VALUES(?, ?, ?, ?, 'UNUSED')",
                couponNo, templateId, userId, t.get("shop_id"));
        return myCoupons(userId, null).stream()
                .filter(m -> id.equals(((Number) m.get("id")).longValue())).findFirst()
                .orElseThrow(() -> new BusinessException(500, "领取失败"));
    }

    private Long currentUserIdOrNull() {
        try { return AuthContext.currentUserId(); } catch (Exception e) { return null; }
    }

    /** 新用户：没有已支付订单（取消/未支付不算） */
    private boolean isNewUser(Long userId) {
        if (userId == null) return false;
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_main WHERE user_id = ? AND paid_at IS NOT NULL", Long.class, userId);
        return n == null || n == 0;
    }

    public List<Map<String, Object>> myCoupons(Long userId, String status) {
        String sql = """
                SELECT uc.id, uc.coupon_no AS couponNo, uc.template_id AS templateId, uc.status,
                       CASE WHEN uc.status = 'UNUSED' AND ct.end_at < NOW() THEN 'EXPIRED' ELSE uc.status END AS displayStatus,
                       ct.name, ct.type, ct.shop_id AS shopId, COALESCE(s.shop_name, '平台') AS shopName,
                       ct.amount, ct.min_amount AS minAmount, ct.start_at AS startAt, ct.end_at AS endAt,
                       ct.description, uc.claimed_at AS claimedAt, uc.used_at AS usedAt,
                       uc.order_id AS orderId, uc.order_no AS orderNo
                FROM user_coupon uc
                JOIN coupon_template ct ON ct.id = uc.template_id
                LEFT JOIN shop s ON s.id = ct.shop_id
                WHERE uc.user_id = ?
                """;
        List<Object> args = new ArrayList<>();
        args.add(userId);
        String st = status == null ? null : status.trim().toUpperCase();
        if (st != null && !st.isEmpty() && !"ALL".equals(st)) {
            if ("EXPIRED".equals(st)) {
                sql += " AND uc.status = 'UNUSED' AND ct.end_at < NOW() ";
            } else {
                sql += " AND uc.status = ? ";
                args.add(st);
            }
        }
        sql += " ORDER BY uc.id DESC";
        return jdbcTemplate.queryForList(sql, args.toArray());
    }

    /** 校验优惠券并计算各店铺分摊；返回 discount/shopDiscounts/userCouponId/templateId/name/type */
    public Map<String, Object> prepareCoupon(Long userId, Long userCouponId, BigDecimal totalGoods,
                                             BigDecimal totalFreight, Map<Long, BigDecimal> goodsByShop) {
        if (userCouponId == null) return null;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT uc.id, uc.user_id AS userId, uc.status, uc.template_id AS templateId,
                       ct.name, ct.type, ct.shop_id AS shopId, ct.amount, ct.min_amount AS minAmount,
                       ct.start_at AS startAt, ct.end_at AS endAt, ct.status AS templateStatus
                FROM user_coupon uc JOIN coupon_template ct ON ct.id = uc.template_id
                WHERE uc.id = ? FOR UPDATE
                """, userCouponId);
        if (rows.isEmpty() || !userId.equals(((Number) rows.get(0).get("userId")).longValue())) {
            throw new BusinessException(404, "优惠券不存在");
        }
        Map<String, Object> c = rows.get(0);
        if (!"UNUSED".equals(String.valueOf(c.get("status")))) throw new BusinessException("优惠券已使用或已失效");
        if (!"ACTIVE".equals(String.valueOf(c.get("templateStatus")))) throw new BusinessException("优惠券已停用");
        LocalDateTime now = LocalDateTime.now();
        if (toLdt(c.get("startAt")).isAfter(now)) throw new BusinessException("优惠券尚未到使用时间");
        if (toLdt(c.get("endAt")).isBefore(now)) throw new BusinessException("优惠券已过期");
        String type = String.valueOf(c.get("type"));
        Long shopId = c.get("shopId") == null ? null : ((Number) c.get("shopId")).longValue();
        BigDecimal eligible = "SHOP".equals(type) ? goodsByShop.getOrDefault(shopId, BigDecimal.ZERO) : totalGoods;
        BigDecimal min = nz((BigDecimal) c.get("minAmount"));
        if (eligible.compareTo(min) < 0) {
            throw new BusinessException("未达到优惠券使用门槛：商品金额需满 ¥" + min.toPlainString());
        }
        BigDecimal discount = nz((BigDecimal) c.get("amount"));
        if (discount.compareTo(eligible) > 0) discount = eligible;
        // 至少保留 0.01 元实付，避免 0 元单支付异常
        BigDecimal maxAllowed = totalGoods.add(totalFreight).subtract(new BigDecimal("0.01"));
        if (maxAllowed.signum() < 0) maxAllowed = BigDecimal.ZERO;
        if (discount.compareTo(maxAllowed) > 0) discount = maxAllowed;
        discount = discount.setScale(2, RoundingMode.HALF_UP);

        Map<Long, BigDecimal> allocation = new LinkedHashMap<>();
        if ("SHOP".equals(type)) {
            if (discount.signum() > 0) allocation.put(shopId, discount);
        } else if (discount.signum() > 0 && totalGoods.signum() > 0) {
            BigDecimal remaining = discount;
            List<Long> shopIds = new ArrayList<>(goodsByShop.keySet());
            for (int i = 0; i < shopIds.size(); i++) {
                Long sid = shopIds.get(i);
                BigDecimal part;
                if (i == shopIds.size() - 1) {
                    part = remaining;
                } else {
                    part = discount.multiply(goodsByShop.get(sid)).divide(totalGoods, 2, RoundingMode.HALF_UP);
                    if (part.compareTo(remaining) > 0) part = remaining;
                    remaining = remaining.subtract(part);
                }
                if (part.signum() > 0) allocation.put(sid, part);
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("userCouponId", userCouponId);
        res.put("templateId", ((Number) c.get("templateId")).longValue());
        res.put("couponName", String.valueOf(c.get("name")));
        res.put("couponType", type);
        res.put("discount", discount);
        res.put("shopDiscounts", allocation);
        return res;
    }

    public void recordCouponUsed(Map<String, Object> coupon, OrderMain order) {
        if (coupon == null) return;
        Long userCouponId = ((Number) coupon.get("userCouponId")).longValue();
        BigDecimal discount = nz((BigDecimal) coupon.get("discount"));
        jdbcTemplate.update("UPDATE user_coupon SET status = 'USED', used_at = NOW(), order_id = ?, order_no = ? WHERE id = ? AND status = 'UNUSED'",
                order.getId(), order.getOrderNo(), userCouponId);
        String allocJson;
        try { allocJson = objectMapper.writeValueAsString(coupon.get("shopDiscounts")); } catch (Exception e) { allocJson = "{}"; }
        jdbcTemplate.update("""
                INSERT INTO order_coupon(order_id, order_no, user_coupon_id, template_id, coupon_name, coupon_type,
                                         discount_amount, allocation_json, status)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'USED')
                """, order.getId(), order.getOrderNo(), userCouponId,
                ((Number) coupon.get("templateId")).longValue(), coupon.get("couponName"),
                coupon.get("couponType"), discount, allocJson);
    }

    public Map<String, Object> orderCoupon(Long orderId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, order_id AS orderId, coupon_name AS couponName, coupon_type AS couponType,
                       discount_amount AS discountAmount, allocation_json AS allocationJson, status
                FROM order_coupon WHERE order_id = ?
                """, orderId);
        if (rows.isEmpty()) return null;
        Map<String, Object> m = new LinkedHashMap<>(rows.get(0));
        String aj = (String) m.remove("allocationJson");
        try { m.put("allocation", aj == null ? Map.of() : objectMapper.readValue(aj, Map.class)); }
        catch (Exception e) { m.put("allocation", Map.of()); }
        return m;
    }

    public boolean releaseCouponForOrder(Long orderId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, user_coupon_id FROM order_coupon WHERE order_id = ? AND status = 'USED'", orderId);
        if (rows.isEmpty()) return false;
        for (Map<String, Object> r : rows) {
            jdbcTemplate.update("UPDATE order_coupon SET status = 'RELEASED' WHERE id = ?", r.get("id"));
            jdbcTemplate.update("UPDATE user_coupon SET status = 'UNUSED', used_at = NULL, order_id = NULL, order_no = NULL WHERE id = ? AND status = 'USED'",
                    r.get("user_coupon_id"));
        }
        return true;
    }

    // ================= 商品评价 =================

    @Transactional
    public List<Map<String, Object>> createReviews(Long userId, Long orderId, Map<String, Object> body) {
        List<Map<String, Object>> orderRows = jdbcTemplate.queryForList(
                "SELECT id, user_id FROM order_main WHERE id = ?", orderId);
        if (orderRows.isEmpty() || !userId.equals(((Number) orderRows.get(0).get("user_id")).longValue())) {
            throw new BusinessException(404, "订单不存在");
        }
        Object rawItems = body == null ? null : body.get("items");
        if (!(rawItems instanceof List<?> items) || items.isEmpty()) throw new BusinessException("请提交评价内容");
        List<Map<String, Object>> created = new ArrayList<>();
        for (Object raw : items) {
            if (!(raw instanceof Map<?, ?> m)) continue;
            Long itemId = parseLong(m.get("orderItemId"));
            if (itemId == null) throw new BusinessException("缺少 orderItemId");
            int rating = intVal(m.get("rating"), 5);
            if (rating < 1 || rating > 5) throw new BusinessException("评分必须在 1~5 星之间");
            String content = trim(m.get("content"));
            if (content == null) content = "";
            if (content.length() > 1000) throw new BusinessException("评价内容不能超过 1000 字");
            List<Map<String, Object>> itemRows = jdbcTemplate.queryForList("""
                    SELECT oi.id, oi.order_id, oi.shop_id, oi.spu_id, oi.sku_id, os.status AS subStatus
                    FROM order_item oi JOIN order_sub os ON os.id = oi.sub_order_id
                    WHERE oi.id = ? AND oi.order_id = ?
                    """, itemId, orderId);
            if (itemRows.isEmpty()) throw new BusinessException("订单商品不存在");
            Map<String, Object> it = itemRows.get(0);
            if (!"COMPLETED".equals(String.valueOf(it.get("subStatus")))) {
                throw new BusinessException("确认收货后才可评价");
            }
            String imagesJson = "[]";
            if (m.get("images") instanceof List<?> imgs && !imgs.isEmpty()) {
                try { imagesJson = objectMapper.writeValueAsString(imgs); } catch (Exception ignored) {}
            }
            boolean anonymous = Boolean.parseBoolean(String.valueOf(m.get("anonymous")));
            String hit = riskService.sensitiveHit(content);
            boolean hidden = hit != null;
            try {
                Long id = insertAndGetId("""
                        INSERT INTO product_review(order_id, order_item_id, user_id, shop_id, spu_id, sku_id,
                                                   rating, content, images_json, anonymous, hidden)
                        VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, orderId, itemId, userId, it.get("shop_id"), it.get("spu_id"), it.get("sku_id"),
                        rating, content, imagesJson, anonymous ? 1 : 0, hidden ? 1 : 0);
                if (hidden) {
                    riskService.recordException("CONTENT", "MEDIUM", "评价命中敏感词已自动隐藏",
                            "评价 #" + id + " 命中「" + hit + "」，已自动隐藏，请抽查处理。",
                            "PRODUCT_REVIEW", id, ((Number) it.get("shop_id")).longValue());
                }
                created.add(reviewById(id));
            } catch (DuplicateKeyException e) {
                throw new BusinessException("该商品已评价，请勿重复提交");
            }
        }
        if (created.isEmpty()) throw new BusinessException("请提交评价内容");
        return created;
    }

    private Map<String, Object> reviewById(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT pr.id, pr.order_id AS orderId, pr.order_item_id AS orderItemId, pr.user_id AS userId,
                       pr.shop_id AS shopId, pr.spu_id AS spuId, pr.sku_id AS skuId, pr.rating, pr.content,
                       pr.images_json AS imagesJson, pr.anonymous, pr.reply, pr.replied_at AS repliedAt,
                       pr.created_at AS createdAt, oi.spu_name AS spuName, oi.sku_code AS skuCode,
                       CASE WHEN pr.anonymous = 1 THEN '匿名用户' ELSE COALESCE(u.nickname, u.username) END AS userName
                FROM product_review pr JOIN order_item oi ON oi.id = pr.order_item_id
                LEFT JOIN sys_user u ON u.id = pr.user_id WHERE pr.id = ?
                """, id).stream().findFirst().orElseThrow(() -> new BusinessException(404, "评价不存在"));
    }

    /** 买家对本人已发布的评价追加一次追评，原评价内容不变 */
    @Transactional
    public Map<String, Object> appendReview(Long userId, Long reviewId, String content, List<String> images) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, user_id, append_content FROM product_review WHERE id = ? AND hidden = 0", reviewId);
        if (!((Number) row.get("user_id")).equals(userId.longValue())) throw new BusinessException("只能追评自己的评价");
        if (row.get("append_content") != null && !String.valueOf(row.get("append_content")).isBlank()) {
            throw new BusinessException("该评价已追评，不能重复追评");
        }
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) throw new BusinessException("追评内容不能为空");
        if (text.length() > 500) throw new BusinessException("追评不能超过 500 字");
        String imgs = "[]";
        try { imgs = objectMapper.writeValueAsString(images == null ? List.of() : images.subList(0, Math.min(6, images.size()))); }
        catch (Exception ignored) { }
        jdbcTemplate.update("UPDATE product_review SET append_content = ?, append_images_json = ?, appended_at = NOW() WHERE id = ?",
                text, imgs, reviewId);
        return Map.of("reviewId", reviewId, "appendContent", text);
    }

    public Map<String, Object> productReviews(Long spuId, int page, int size, Integer ratingMin, Integer ratingMax, Boolean hasImages, Long viewerId) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 50);
        StringBuilder where = new StringBuilder(" WHERE pr.spu_id = ? AND pr.hidden = 0 ");
        List<Object> args = new ArrayList<>();
        args.add(spuId);
        if (ratingMin != null) {
            where.append(" AND pr.rating >= ? ");
            args.add(Math.max(1, Math.min(5, ratingMin)));
        }
        if (ratingMax != null) {
            where.append(" AND pr.rating <= ? ");
            args.add(Math.max(1, Math.min(5, ratingMax)));
        }
        if (Boolean.TRUE.equals(hasImages)) {
            where.append(" AND pr.images_json IS NOT NULL AND pr.images_json <> '' AND pr.images_json <> '[]' ");
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product_review pr" + where, Long.class, args.toArray());
        Map<String, Object> avgRow = jdbcTemplate.queryForMap(
                "SELECT COALESCE(AVG(rating), 0) AS avgRating, COUNT(*) AS total FROM product_review WHERE spu_id = ? AND hidden = 0", spuId);
        List<Object> listArgs = new ArrayList<>();
        listArgs.add(viewerId == null ? 0L : viewerId);
        listArgs.addAll(args);
        listArgs.add((p - 1) * s);
        listArgs.add(s);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT pr.id, pr.rating, pr.content, pr.images_json AS imagesJson, pr.anonymous,
                       pr.reply, pr.replied_at AS repliedAt, pr.created_at AS createdAt,
                       pr.append_content AS appendContent, pr.append_images_json AS appendImagesJson,
                       pr.appended_at AS appendedAt,
                       CASE WHEN pr.user_id = ? THEN 1 ELSE 0 END AS isMine,
                       CASE WHEN pr.anonymous = 1 THEN '匿名用户' ELSE COALESCE(u.nickname, u.username) END AS userName,
                       oi.spu_name AS spuName, oi.sku_code AS skuCode, pr.sku_id AS skuId
                FROM product_review pr JOIN order_item oi ON oi.id = pr.order_item_id
                LEFT JOIN sys_user u ON u.id = pr.user_id
                """ + where + " ORDER BY pr.id DESC LIMIT ?, ?", listArgs.toArray());
        for (Map<String, Object> m : list) {
            m.put("images", parseJsonList((String) m.remove("imagesJson")));
            m.put("appendImages", parseJsonList((String) m.remove("appendImagesJson")));
            m.put("isMine", ((Number) m.getOrDefault("isMine", 0)).intValue() == 1);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("list", list);
        res.put("total", total == null ? 0 : total);
        res.put("page", p);
        res.put("size", s);
        res.put("avgRating", avgRow.get("avgRating"));
        return res;
    }

    public PageResult<Map<String, Object>> shopReviews(Long userId, Long shopId, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 50);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product_review WHERE shop_id = ? AND hidden = 0", Long.class, shopId);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT pr.id, pr.order_id AS orderId, pr.spu_id AS spuId, pr.sku_id AS skuId, pr.rating,
                       pr.content, pr.images_json AS imagesJson, pr.reply, pr.replied_at AS repliedAt,
                       pr.hidden, pr.created_at AS createdAt, oi.spu_name AS spuName, oi.sku_code AS skuCode,
                       CASE WHEN pr.anonymous = 1 THEN '匿名用户' ELSE COALESCE(u.nickname, u.username) END AS userName
                FROM product_review pr JOIN order_item oi ON oi.id = pr.order_item_id
                LEFT JOIN sys_user u ON u.id = pr.user_id
                WHERE pr.shop_id = ? AND pr.hidden = 0 ORDER BY pr.id DESC LIMIT ?, ?
                """, shopId, (p - 1) * s, s);
        for (Map<String, Object> m : list) m.put("images", parseJsonList((String) m.remove("imagesJson")));
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    @Transactional
    public Map<String, Object> replyReview(Long userId, Long shopId, Long reviewId, String reply) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        if (reply == null || reply.trim().length() < 1 || reply.trim().length() > 1000) {
            throw new BusinessException("回复内容需为 1~1000 字");
        }
        String hit = riskService.sensitiveHit(reply);
        if (hit != null) {
            riskService.recordException("CONTENT", "LOW", "商家评价回复命中敏感词被拦截",
                    "店铺 #" + shopId + " 对评价 #" + reviewId + " 的回复命中「" + hit + "」，已拒绝发布。",
                    "PRODUCT_REVIEW", reviewId, shopId);
            throw new BusinessException("回复包含敏感词「" + hit + "」，已被拦截，请修改后再提交");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT shop_id FROM product_review WHERE id = ?", reviewId);
        if (rows.isEmpty() || ((Number) rows.get(0).get("shop_id")).longValue() != shopId) {
            throw new BusinessException(404, "评价不存在");
        }
        jdbcTemplate.update("UPDATE product_review SET reply = ?, replied_at = NOW() WHERE id = ?", reply.trim(), reviewId);
        return reviewById(reviewId);
    }

    public PageResult<Map<String, Object>> myReviews(Long userId, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 50);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product_review WHERE user_id = ?", Long.class, userId);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT pr.id, pr.order_id AS orderId, pr.order_item_id AS orderItemId, pr.spu_id AS spuId, pr.rating, pr.content,
                       pr.images_json AS imagesJson, pr.reply, pr.replied_at AS repliedAt,
                       pr.created_at AS createdAt, oi.spu_name AS spuName, oi.sku_code AS skuCode
                FROM product_review pr JOIN order_item oi ON oi.id = pr.order_item_id
                WHERE pr.user_id = ? ORDER BY pr.id DESC LIMIT ?, ?
                """, userId, (p - 1) * s, s);
        for (Map<String, Object> m : list) m.put("images", parseJsonList((String) m.remove("imagesJson")));
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    // ================= 通知 =================

    public void notify(Long userId, String type, String title, String content, String bizType, Long bizId) {
        if (userId == null) return;
        if (content != null && content.length() > 500) content = content.substring(0, 500);
        jdbcTemplate.update("""
                INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                VALUES(?, ?, ?, ?, ?, ?)
                """, userId, type, title, content, bizType, bizId);
        Map<String, Object> push = new LinkedHashMap<>();
        push.put("type", type);
        push.put("title", title);
        push.put("content", content);
        push.put("bizType", bizType);
        push.put("bizId", bizId);
        chatWebSocketHandler.pushNotification(userId, push);
    }

    public PageResult<Map<String, Object>> listNotifications(Long userId, int page, int size) {
        return listNotifications(userId, page, size, null);
    }

    public PageResult<Map<String, Object>> listNotifications(Long userId, int page, int size, String category) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 50);
        String cond = notificationTypeCondition(category);
        String where = "WHERE user_id = ?" + (cond == null ? "" : " AND " + cond);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notification " + where, Long.class, userId);
        String sql = "SELECT id, type, title, content, biz_type AS bizType, biz_id AS bizId, "
                + "read_flag AS readFlag, created_at AS createdAt FROM notification " + where
                + " ORDER BY id DESC LIMIT ?, ?";
        List<Map<String, Object>> list = jdbcTemplate.queryForList(sql, userId, (p - 1) * s, s);
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    public long unreadCount(Long userId) {
        Long n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id = ? AND read_flag = 0", Long.class, userId);
        return n == null ? 0 : n;
    }

    public long unreadCount(Long userId, String category) {
        String cond = notificationTypeCondition(category);
        if (cond == null) return unreadCount(userId);
        Long n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE user_id = ? AND read_flag = 0 AND " + cond,
                Long.class, userId);
        return n == null ? 0 : n;
    }

    public Map<String, Long> unreadCountByCategory(Long userId) {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("all", unreadCount(userId));
        result.put("order", unreadCount(userId, "order"));
        result.put("aftersale", unreadCount(userId, "aftersale"));
        result.put("wallet", unreadCount(userId, "wallet"));
        result.put("coupon", unreadCount(userId, "coupon"));
        result.put("system", unreadCount(userId, "system"));
        return result;
    }

    private String notificationTypeCondition(String category) {
        if (category == null || category.isBlank()) return null;
        return switch (category.trim().toLowerCase()) {
            case "order" -> "type IN ('ORDER','PAYMENT')";
            case "aftersale" -> "type = 'AFTERSALE'";
            case "wallet" -> "type = 'WALLET'";
            case "coupon" -> "type = 'COUPON'";
            case "system" -> "type IN ('SYSTEM','ACTIVITY')";
            default -> null;
        };
    }

    public void markRead(Long userId, Long id) {
        jdbcTemplate.update("UPDATE notification SET read_flag = 1 WHERE id = ? AND user_id = ?", id, userId);
    }

    public void markAllRead(Long userId) {
        jdbcTemplate.update("UPDATE notification SET read_flag = 1 WHERE user_id = ? AND read_flag = 0", userId);
    }

    // ================= 营销活动 =================

    @Transactional
    public Map<String, Object> createActivity(Long adminId, Map<String, Object> body) {
        if (body == null) throw new BusinessException("参数不能为空");
        String title = trim(body.get("title"));
        if (title == null || title.length() > 100) throw new BusinessException("请填写不超过 100 字的动标题");
        String type = trim(body.get("type"));
        if (type == null) type = "FULL_REDUCTION";
        type = type.toUpperCase();
        if (!Set.of("FULL_REDUCTION", "DISCOUNT", "NEW_USER").contains(type)) {
            throw new BusinessException("活动类型只能为 FULL_REDUCTION/DISCOUNT/NEW_USER");
        }
        LocalDateTime startAt = dt(body.get("startAt"), LocalDateTime.now());
        LocalDateTime endAt = dt(body.get("endAt"), LocalDateTime.now().plusDays(7));
        if (!endAt.isAfter(startAt)) throw new BusinessException("结束时间必须晚于开始时间");
        String ruleJson;
        Object rule = body.get("rule");
        if (rule == null) rule = body.get("ruleJson");
        try { ruleJson = rule == null ? "{}" : (rule instanceof String s ? s : objectMapper.writeValueAsString(rule)); }
        catch (Exception e) { throw new BusinessException("活动规则格式不正确"); }
        Long shopId = parseLong(body.get("shopId"));
        Long id = insertAndGetId("""
                INSERT INTO marketing_activity(title, type, rule_json, shop_id, start_at, end_at, status, created_by)
                VALUES(?, ?, ?, ?, ?, ?, 'ACTIVE', ?)
                """, title, type, ruleJson, shopId, startAt, endAt, adminId);
        return findActivity(id);
    }

    private Map<String, Object> findActivity(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT a.id, a.title, a.type, a.rule_json AS ruleJson, a.shop_id AS shopId,
                       COALESCE(s.shop_name, '平台') AS shopName, a.start_at AS startAt, a.end_at AS endAt,
                       a.status, a.created_at AS createdAt
                FROM marketing_activity a LEFT JOIN shop s ON s.id = a.shop_id WHERE a.id = ?
                """, id).stream().findFirst().orElseThrow(() -> new BusinessException(404, "活动不存在"));
    }

    public List<Map<String, Object>> listActivities() {
        return jdbcTemplate.queryForList("""
                SELECT a.id, a.title, a.type, a.rule_json AS ruleJson, a.shop_id AS shopId,
                       COALESCE(s.shop_name, '平台') AS shopName, a.start_at AS startAt, a.end_at AS endAt,
                       a.status, a.created_at AS createdAt
                FROM marketing_activity a LEFT JOIN shop s ON s.id = a.shop_id ORDER BY a.id DESC
                """);
    }

    public List<Map<String, Object>> activeActivities() {
        LocalDateTime now = LocalDateTime.now();
        return jdbcTemplate.queryForList("""
                SELECT id, title, type, rule_json AS ruleJson, shop_id AS shopId, start_at AS startAt, end_at AS endAt
                FROM marketing_activity WHERE status = 'ACTIVE' AND start_at <= ? AND end_at >= ? ORDER BY id DESC
                """, now, now);
    }

    public Map<String, Object> updateActivityStatus(Long id, String status) {
        String st = status == null ? "" : status.trim().toUpperCase();
        if (!Set.of("ACTIVE", "PAUSED", "ENDED").contains(st)) throw new BusinessException("状态只能为 ACTIVE/PAUSED/ENDED");
        int n = jdbcTemplate.update("UPDATE marketing_activity SET status = ? WHERE id = ?", st, id);
        if (n == 0) throw new BusinessException(404, "活动不存在");
        return findActivity(id);
    }

    // ================= 首页装修 =================

    public Map<String, Object> getHomeConfig() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : HOME_KEYS) result.put(key, "");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT config_key, config_value FROM system_config WHERE config_key IN ('home.banner_title','home.banner_subtitle','home.notice','home.banners','search.hot_keywords','home.featured_spu_ids')");
        for (Map<String, Object> r : rows) result.put(String.valueOf(r.get("config_key")), r.get("config_value"));
        if (result.get("home.banners") == null || String.valueOf(result.get("home.banners")).isBlank()) {
            result.put("home.banners", "[]");
        }
        return result;
    }

    @Transactional
    public Map<String, Object> updateHomeConfig(Long userId, Map<String, Object> body) {
        if (body == null) throw new BusinessException("参数不能为空");
        for (String key : HOME_KEYS) {
            if (!body.containsKey(key)) continue;
            String val = body.get(key) == null ? "" : String.valueOf(body.get(key)).trim();
            if (val.length() > 2000) throw new BusinessException(key + " 内容过长");
            if ("home.banners".equals(key)) {
                try {
                    Object parsed = objectMapper.readValue(val.isEmpty() ? "[]" : val, Object.class);
                    if (!(parsed instanceof List<?>)) throw new BusinessException("首页 Banner 必须是 JSON 数组");
                } catch (BusinessException e) { throw e; }
                catch (Exception e) { throw new BusinessException("首页 Banner 不是合法 JSON"); }
            }
            if ("home.featured_spu_ids".equals(key) && !val.isEmpty()) {
                for (String part : val.split(",")) {
                    try { Long.parseLong(part.trim()); } catch (Exception e) { throw new BusinessException("精选商品 ID 必须为数字并用逗号分隔"); }
                }
            }
            int n = jdbcTemplate.update("UPDATE system_config SET config_value = ? WHERE config_key = ?", val, key);
            if (n == 0) jdbcTemplate.update("INSERT INTO system_config(config_key, config_value, description) VALUES(?, ?, '首页配置')", key, val);
        }
        evictHomeCache();
        Map<String, Object> saved = getHomeConfig();
        insertHomeVersion(saved, "保存首页装修", userId);
        return saved;
    }

    /** 首页装修版本列表：每个版本保存一份完整配置快照，可直接预览与回滚。 */
    public List<Map<String, Object>> listHomeVersions() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, version_no AS versionNo, snapshot_json AS snapshotJson,
                       change_summary AS summary, created_by AS createdBy, created_at AS createdAt
                FROM home_config_version ORDER BY version_no DESC LIMIT 30
                """);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.get("id"));
            item.put("versionNo", row.get("versionNo"));
            item.put("summary", row.get("summary"));
            item.put("createdBy", row.get("createdBy"));
            item.put("createdAt", row.get("createdAt"));
            try {
                Map<String, Object> snapshot = objectMapper.readValue(
                        String.valueOf(row.get("snapshotJson")), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                item.put("snapshot", snapshot);
                item.put("bannerTitle", snapshot.getOrDefault("home.banner_title", ""));
                item.put("bannerCount", bannerCount(String.valueOf(snapshot.getOrDefault("home.banners", "[]"))));
            } catch (Exception e) {
                item.put("snapshot", Map.of());
                item.put("bannerTitle", "");
                item.put("bannerCount", 0);
            }
            result.add(item);
        }
        return result;
    }

    @Transactional
    public Map<String, Object> rollbackHomeVersion(Long userId, Long versionId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, version_no, snapshot_json FROM home_config_version WHERE id = ?", versionId);
        if (rows.isEmpty()) throw new BusinessException(404, "版本不存在");
        Map<String, Object> row = rows.get(0);
        Map<String, Object> snapshot;
        try {
            snapshot = objectMapper.readValue(String.valueOf(row.get("snapshot_json")),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new BusinessException("版本快照损坏，无法回滚");
        }
        for (String key : HOME_KEYS) {
            if (!snapshot.containsKey(key)) continue;
            String val = snapshot.get(key) == null ? "" : String.valueOf(snapshot.get(key));
            int n = jdbcTemplate.update("UPDATE system_config SET config_value = ? WHERE config_key = ?", val, key);
            if (n == 0) jdbcTemplate.update("INSERT INTO system_config(config_key, config_value, description) VALUES(?, ?, '首页配置')", key, val);
        }
        evictHomeCache();
        Map<String, Object> restored = getHomeConfig();
        insertHomeVersion(restored, "回滚至 v" + row.get("version_no"), userId);
        return restored;
    }

    private int bannerCount(String raw) {
        try {
            Object parsed = objectMapper.readValue(raw == null || raw.isBlank() ? "[]" : raw, Object.class);
            return parsed instanceof List<?> list ? list.size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private void insertHomeVersion(Map<String, Object> config, String summary, Long userId) {
        try {
            Integer next = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(MAX(version_no), 0) + 1 FROM home_config_version", Integer.class);
            jdbcTemplate.update("""
                    INSERT INTO home_config_version(version_no, snapshot_json, change_summary, created_by)
                    VALUES(?, ?, ?, ?)
                    """, next == null ? 1 : next, objectMapper.writeValueAsString(config), summary, userId);
        } catch (Exception e) {
            throw new BusinessException("保存装修版本失败");
        }
    }

    private void evictHomeCache() {
        try {
            redisTemplate.delete(HOME_CACHE_KEY);
        } catch (Exception ignored) {
            // 缓存不可用时依赖 30 秒 TTL 自动过期
        }
    }

    public Map<String, Object> homeContent() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("config", getHomeConfig());
        result.put("activities", activeActivities());
        return result;
    }

    // ================= 运营统计 =================

    public Map<String, Object> adminStats() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userCount", qLong("SELECT COUNT(*) FROM sys_user"));
        m.put("shopCount", qLong("""
                SELECT COUNT(*) FROM shop s WHERE s.status='OPEN'
                  AND EXISTS (SELECT 1 FROM product_spu p WHERE p.shop_id=s.id AND p.status='ON_SALE')
                """));
        m.put("productCount", qLong("SELECT COUNT(*) FROM product_spu WHERE status = 'ON_SALE'"));
        // 与总览“有效订单数”同一口径：已支付且状态有效
        m.put("orderCount", qLong("""
                SELECT COUNT(*) FROM order_main
                WHERE paid_at IS NOT NULL AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
                """));
        m.put("paidOrderCount", qLong("""
                SELECT COUNT(*) FROM order_main
                WHERE paid_at IS NOT NULL AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
                """));
        // 与数据看板统一：GMV 按订单项商品成交额统计，不含运费
        m.put("gmv", qDec("""
                SELECT COALESCE(SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)),0)
                FROM order_item oi JOIN order_main o ON o.id = oi.order_id
                WHERE o.paid_at IS NOT NULL
                """));
        m.put("refundAmount", qDec("SELECT COALESCE(SUM(oi.refunded_amount),0) FROM order_item oi JOIN order_main o ON o.id = oi.order_id WHERE o.paid_at IS NOT NULL AND o.status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')"));
        m.put("commissionAmount", qDec("SELECT COALESCE(SUM(commission_amount - refunded_commission_amount),0) FROM order_commission"));
        m.put("reviewCount", qLong("SELECT COUNT(*) FROM product_review"));
        m.put("avgRating", qDec("SELECT COALESCE(AVG(rating),0) FROM product_review"));
        m.put("couponClaimed", qLong("SELECT COUNT(*) FROM user_coupon"));
        m.put("couponUsed", qLong("SELECT COUNT(*) FROM user_coupon WHERE status = 'USED'"));
        LocalDate today = LocalDate.now();
        m.put("todayOrderCount", jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_main WHERE paid_at >= ?", Long.class, today.atStartOfDay()));
        m.put("todayGmv", jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(oi.total_amount - COALESCE(oi.coupon_amount,0) - COALESCE(oi.refunded_amount,0)),0)
                FROM order_item oi JOIN order_main o ON o.id = oi.order_id
                WHERE o.paid_at >= ? AND o.status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')
                """, BigDecimal.class, today.atStartOfDay()));
        m.put("topSpu", jdbcTemplate.queryForList("""
                SELECT oi.spu_id AS spuId, p.name AS spuName,
                       SUM(oi.quantity - oi.refunded_quantity) AS qty,
                       SUM(oi.total_amount - oi.refunded_amount) AS amount
                FROM order_item oi
                JOIN order_main om ON om.id = oi.order_id
                JOIN product_spu p ON p.id = oi.spu_id AND p.status = 'ON_SALE'
                WHERE om.paid_at IS NOT NULL
                  AND p.name NOT LIKE '%测试%' AND p.name NOT LIKE '%E2E%'
                  AND p.name NOT LIKE '%验收%' AND p.name NOT LIKE '%冒烟%' AND p.name NOT LIKE '%喵测%'
                GROUP BY oi.spu_id, p.name
                HAVING SUM(oi.quantity - oi.refunded_quantity) > 0
                ORDER BY qty DESC LIMIT 5
                """));
        return m;
    }

    // ================= 内部工具 =================

    private Long insertAndGetId(String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private long qLong(String sql) {
        Long v = jdbcTemplate.queryForObject(sql, Long.class);
        return v == null ? 0 : v;
    }

    private BigDecimal qDec(String sql) {
        BigDecimal v = jdbcTemplate.queryForObject(sql, BigDecimal.class);
        return v == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : v.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : v.setScale(2, RoundingMode.HALF_UP); }
    private List<Object> parseJsonList(String s) {
        if (s == null || s.isBlank()) return List.of();
        try { return objectMapper.readValue(s, List.class); } catch (Exception e) { return List.of(); }
    }
    private String trim(Object v) { if (v == null) return null; String s = v.toString().trim(); return s.isEmpty() ? null : s; }
    private BigDecimal dec(Object v) {
        if (v == null || v.toString().isBlank()) return null;
        try { return new BigDecimal(v.toString().trim()); } catch (Exception e) { throw new BusinessException("金额格式不正确"); }
    }
    private int intVal(Object v, int def) {
        if (v == null || v.toString().isBlank()) return def;
        try { return Integer.parseInt(v.toString().trim()); } catch (Exception e) { throw new BusinessException("数字格式不正确"); }
    }
    private Long parseLong(Object v) {
        if (v == null || v.toString().isBlank()) return null;
        try { return Long.valueOf(v.toString().trim()); } catch (Exception e) { throw new BusinessException("ID 格式不正确"); }
    }
    private LocalDateTime toLdt(Object v) {
        if (v instanceof LocalDateTime ldt) return ldt;
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime();
        if (v instanceof java.util.Date d) return new java.sql.Timestamp(d.getTime()).toLocalDateTime();
        return LocalDateTime.parse(v.toString().replace(' ', 'T'));
    }
    private LocalDateTime dt(Object v, LocalDateTime def) {
        if (v == null || v.toString().isBlank()) return def;
        try {
            String s = v.toString().trim().replace(' ', 'T');
            return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s);
        } catch (Exception e) { throw new BusinessException("时间格式不正确，请使用 yyyy-MM-dd HH:mm:ss"); }
    }
}
