package com.miaomiao.risk.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审核自动化后的平台监管中枢：敏感词、异常清单、违规记录、处置通知、举报与申诉。
 * 这里只做数据侧动作，不反向依赖商品/店铺服务，避免循环依赖。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RiskService {

    /** 命中后需要人工核实的举报类型 */
    private static final List<String> HIGH_RISK_REPORT_REASONS = List.of(
            "违禁品", "诈骗", "假货", "假冒", "毒品", "色情", "假币", "枪支");
    private static final List<String> FALLBACK_WORDS = List.of(
            "违禁", "毒品", "冰毒", "海洛因", "大麻", "枪支", "弹药", "炸药", "雷管", "仿真枪",
            "管制刀具", "假币", "假钞", "假证", "办证", "代开发票", "赌博", "博彩", "洗钱", "诈骗",
            "传销", "淫秽", "色情", "招嫖", "卖淫", "裸聊", "迷药", "窃听器", "黑客", "木马",
            "刷单", "代孕", "器官买卖", "高利贷", "处方药");

    private final JdbcTemplate jdbc;
    private final ShopAccessService shopAccess;

    // ------------------------------------------------------------------
    // 敏感词
    // ------------------------------------------------------------------

    public String sensitiveHit(String... texts) {
        List<String> words = new ArrayList<>(FALLBACK_WORDS);
        try {
            words.addAll(jdbc.queryForList(
                    "SELECT word FROM sensitive_word WHERE enabled = 1", String.class));
        } catch (Exception ignored) {
            // 表未就绪时退回内置词库，保证审核链路不中断
        }
        for (String text : texts) {
            if (text == null || text.isBlank()) continue;
            for (String word : words) {
                if (word != null && !word.isBlank() && text.contains(word)) {
                    return word;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // 异常清单 / 违规
    // ------------------------------------------------------------------

    @Transactional
    public Long recordException(String type, String level, String title, String detail,
                                String targetType, Long targetId, Long shopId) {
        jdbc.update("""
                INSERT INTO risk_exception(type, level, title, detail, target_type, target_id, shop_id, status)
                VALUES(?, ?, ?, ?, ?, ?, ?, 'OPEN')
                """, type, level == null ? "MEDIUM" : level, title, detail, targetType, targetId, shopId);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (shopId != null && ("HIGH".equals(level) || "CRITICAL".equals(level))) {
            notifyShop(shopId, "平台风险提醒", title,
                    targetType == null ? "RISK" : targetType, targetId);
        }
        return id;
    }

    @Transactional
    public void recordViolation(Long shopId, String type, String detail, Long targetId) {
        if (shopId == null) return;
        jdbc.update("""
                INSERT INTO merchant_violation(shop_id, type, target_type, target_id, reason)
                VALUES(?, ?, 'PRODUCT', ?, ?)
                """, shopId, type, targetId, detail);
        jdbc.update("UPDATE shop SET violation_count = violation_count + 1 WHERE id = ?", shopId);
        Integer onSale = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_spu WHERE shop_id = ? AND status = 'ON_SALE'", Integer.class, shopId);
        Long limit = jdbc.query("SELECT listing_limit FROM shop WHERE id = ?",
                rs -> rs.next() ? (Long) rs.getObject(1, Long.class) : null, shopId);
        if (limit == null && onSale != null && onSale >= 3) {
            jdbc.update("UPDATE shop SET listing_limit = ? WHERE id = ?", Math.max(3, onSale), shopId);
            recordException("LISTING_LIMIT", "HIGH", "商家违规累计，已限制上架数量",
                    "累计违规达到阈值，在售 " + onSale + " 件，已限制新上架；管理员核实后可解除。",
                    "SHOP", shopId, shopId);
        }
    }

    public void clearListingLimit(Long adminId, Long shopId, String remark) {
        if (remark == null || remark.trim().length() < 2) throw new BusinessException("请填写解除原因");
        Shop shop = shopAccess.requireShop(shopId);
        if (shop.getListingLimit() == null) throw new BusinessException("该店铺当前没有上架限制");
        jdbc.update("UPDATE shop SET listing_limit = NULL WHERE id = ?", shopId);
        jdbc.update("UPDATE risk_exception SET status = 'RESOLVED', action = 'RESTORE', resolution = ?, handled_by = ?, handled_at = NOW() WHERE shop_id = ? AND type = 'LISTING_LIMIT' AND status = 'OPEN'",
                remark.trim(), adminId, shopId);
        jdbc.update("""
                INSERT INTO audit_log(operator_id, action, target_type, target_id, detail, before_value, after_value)
                VALUES(?, 'SHOP_LISTING_LIMIT_CLEAR', 'SHOP', ?, ?, ?, 'NULL')
                """, adminId, String.valueOf(shopId), remark.trim(),
                shop.getListingLimit() == null ? null : String.valueOf(shop.getListingLimit()));
        notifyShop(shopId, "上架限制已解除", "平台已解除你的店铺上架数量限制：" + remark.trim(), "SHOP", shopId);
    }

    public PageResult<Map<String, Object>> listExceptions(String type, String status, String keyword,
                                                           int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (type != null && !type.isBlank()) {
            where.append(" AND e.type = ?");
            args.add(type.trim());
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND e.status = ?");
            args.add(status.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (e.title LIKE ? OR e.detail LIKE ? OR s.shop_name LIKE ?)");
            String kw = "%" + keyword.trim() + "%";
            args.add(kw); args.add(kw); args.add(kw);
        }
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM risk_exception e LEFT JOIN shop s ON s.id = e.shop_id" + where,
                Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add((safePage - 1) * safeSize);
        pageArgs.add(safeSize);
        List<Map<String, Object>> list = jdbc.queryForList("""
                SELECT e.id, e.type, e.level, e.title, e.detail, e.target_type AS targetType,
                       e.target_id AS targetId, e.shop_id AS shopId, s.shop_name AS shopName,
                       e.status, e.action, e.resolution, e.handled_by AS handledBy,
                       e.handled_at AS handledAt, e.created_at AS createdAt
                FROM risk_exception e LEFT JOIN shop s ON s.id = e.shop_id
                """ + where + " ORDER BY e.id DESC LIMIT ?, ?", pageArgs.toArray());
        return new PageResult<>(list, total == null ? 0 : total, safePage, safeSize);
    }

    @Transactional
    public void resolveException(Long adminId, Long id, String action, String remark) {
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM risk_exception WHERE id = ?", id);
        String targetType = str(row.get("target_type"));
        Long targetId = longOf(row.get("target_id"));
        Long shopId = longOf(row.get("shop_id"));
        boolean appeal = "APPEAL".equals(str(row.get("type")));
        String act = action == null ? "RESOLVE" : action.trim().toUpperCase();
        if ("PRODUCT".equals(targetType) && targetId != null) {
            if ("DELIST".equals(act) || "REJECT".equals(act)) {
                freezeProduct(targetId, "管理员依据异常清单下架：" + safeRemark(remark));
                recordViolation(shopId, "ADMIN_DELIST", safeRemark(remark), targetId);
            } else if ("RESTORE".equals(act)) {
                restoreProduct(targetId);
                notifyShop(shopId, "商品已恢复", "你被拦截的商品已通过核查，现已恢复销售。", "PRODUCT", targetId);
            }
        }
        if ("SHOP".equals(targetType) && shopId != null && "RESTORE".equals(act)) {
            Shop shop = shopAccess.requireShop(shopId);
            jdbc.update("UPDATE shop SET status = 'OPEN' WHERE id = ?", shopId);
            logShopStatus(shopId, shop.getStatus(), "OPEN", "异常核查通过恢复营业：" + safeRemark(remark), adminId);
            notifyShop(shopId, "店铺已恢复营业", "平台已完成核查，你的店铺恢复正常营业。", "SHOP", shopId);
        }
        if ("SHOP".equals(targetType) && shopId != null && "CLOSE".equals(act)) {
            Shop shop = shopAccess.requireShop(shopId);
            jdbc.update("UPDATE shop SET status = 'CLOSED' WHERE id = ?", shopId);
            logShopStatus(shopId, shop.getStatus(), "CLOSED", safeRemark(remark), adminId);
            notifyShop(shopId, "店铺已关闭", "平台依据核查结果关闭店铺：" + safeRemark(remark), "SHOP", shopId);
        }
        if (appeal) {
            boolean approve = "RESTORE".equals(act);
            resolvePendingAppeal(shopId, targetType, targetId, approve, safeRemark(remark), adminId);
            if (!approve) {
                notifyShop(shopId, "申诉未通过", "平台复核后维持原处置：" + safeRemark(remark),
                        targetType, targetId);
            }
        }
        jdbc.update("""
                UPDATE risk_exception SET status = 'RESOLVED', action = ?, resolution = ?,
                       handled_by = ?, handled_at = NOW() WHERE id = ?
                """, act, safeRemark(remark), adminId, id);
    }

    /** 系统拦截页直接处理申诉时，同步关闭商家申诉单，避免申诉页仍显示待处理。 */
    private void resolvePendingAppeal(Long shopId, String targetType, Long targetId,
                                      boolean approve, String remark, Long adminId) {
        if (shopId == null || targetType == null || targetId == null) return;
        jdbc.update("""
                UPDATE merchant_appeal
                SET status = ?, result = ?, handled_by = ?, handled_at = NOW()
                WHERE shop_id = ? AND target_type = ? AND target_id = ? AND status = 'PENDING'
                """, approve ? "APPROVED" : "REJECTED", remark, adminId, shopId, targetType, targetId);
    }

    public List<Map<String, Object>> listViolations(Long shopId) {
        return jdbc.queryForList("""
                SELECT id, type, target_type AS targetType, target_id AS targetId, reason, created_at AS createdAt
                FROM merchant_violation WHERE shop_id = ? ORDER BY id DESC LIMIT 100
                """, shopId);
    }

    public void logShopStatus(Long shopId, String from, String to, String reason, Long operatorId) {
        jdbc.update("""
                INSERT INTO shop_status_log(shop_id, from_status, to_status, reason, operator_id)
                VALUES(?, ?, ?, ?, ?)
                """, shopId, from, to, reason, operatorId);
    }

    // ------------------------------------------------------------------
    // 通知
    // ------------------------------------------------------------------

    public void notifyShop(Long shopId, String title, String content, String bizType, Long bizId) {
        if (shopId == null) return;
        List<Long> userIds = new ArrayList<>();
        try {
            userIds.addAll(jdbc.queryForList("""
                    SELECT m.user_id FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                    """, Long.class, shopId));
        } catch (Exception ignored) { }
        try {
            userIds.addAll(jdbc.queryForList("""
                    SELECT user_id FROM shop_staff WHERE shop_id = ? AND status = 'ACTIVE'
                    """, Long.class, shopId));
        } catch (Exception ignored) { }
        userIds.stream().filter(java.util.Objects::nonNull).distinct().forEach(uid ->
                notifyUser(uid, title, content, bizType, bizId));
    }

    public void notifyUser(Long userId, String title, String content, String bizType, Long bizId) {
        if (userId == null) return;
        try {
            jdbc.update("""
                    INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                    VALUES(?, 'SYSTEM', ?, ?, ?, ?)
                    """, userId, title, content, bizType, bizId);
        } catch (Exception e) {
            log.warn("发送站内通知失败 userId={}: {}", userId, e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 商品冻结 / 恢复（供处置与举报共用）
    // ------------------------------------------------------------------

    public void freezeProduct(Long spuId, String reason) {
        jdbc.update("""
                UPDATE product_spu
                SET status_before_freeze = CASE WHEN status IN ('ON_SALE','OFF_SALE') THEN status ELSE status_before_freeze END,
                    status = 'FROZEN', approved = 0, reject_reason = ?
                WHERE id = ? AND status <> 'FROZEN'
                """, reason, spuId);
        insertReview(spuId, "FREEZE", reason);
        Long shopId = jdbc.query("SELECT shop_id FROM product_spu WHERE id = ?",
                rs -> rs.next() ? rs.getLong(1) : null, spuId);
        notifyShop(shopId, "商品被平台下架", "商品因「" + reason + "」已被强制下架，可在商家端提交申诉。", "PRODUCT", spuId);
    }

    public void restoreProduct(Long spuId) {
        jdbc.update("""
                UPDATE product_spu
                SET status = CASE WHEN status_before_freeze = 'OFF_SALE' THEN 'OFF_SALE' ELSE 'ON_SALE' END,
                    approved = 1, stock_auto_off = 0, reject_reason = NULL
                WHERE id = ? AND status = 'FROZEN'
                """, spuId);
        insertReview(spuId, "UNFREEZE", "平台恢复商品");
    }

    private void insertReview(Long spuId, String action, String reason) {
        jdbc.update("""
                INSERT INTO product_review_record(spu_id, action, operator_id, operator_name, reason)
                VALUES(?, ?, 0, '系统', ?)
                """, spuId, action, reason);
    }

    // ------------------------------------------------------------------
    // 举报
    // ------------------------------------------------------------------

    @Transactional
    public void createReport(Long userId, String targetType, Long targetId, String reason,
                             String detail, String evidence) {
        String type = targetType == null ? "" : targetType.trim().toUpperCase();
        if (!"PRODUCT".equals(type) && !"SHOP".equals(type)) {
            throw new BusinessException("举报对象只能为商品或店铺");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("请选择举报原因");
        }
        Long shopId = null;
        String targetName = "";
        if ("PRODUCT".equals(type)) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT shop_id, name FROM product_spu WHERE id = ?", targetId);
            if (rows.isEmpty()) throw new BusinessException("举报的商品不存在");
            shopId = longOf(rows.get(0).get("shop_id"));
            targetName = str(rows.get(0).get("name"));
        } else {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, shop_name FROM shop WHERE id = ?", targetId);
            if (rows.isEmpty()) throw new BusinessException("举报的店铺不存在");
            shopId = longOf(rows.get(0).get("id"));
            targetName = str(rows.get(0).get("shop_name"));
        }
        boolean high = HIGH_RISK_REPORT_REASONS.stream().anyMatch(reason::contains);
        jdbc.update("""
                INSERT INTO product_report(target_type, target_id, shop_id, user_id, reason, detail, evidence,
                                           risk_level, status)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, type, targetId, shopId, userId, reason.trim(), detail, evidence,
                high ? "HIGH" : "MEDIUM", high ? "HIDDEN" : "PENDING");
        if (high && "PRODUCT".equals(type)) {
            freezeProduct(targetId, "高风险举报自动隐藏：" + reason);
        }
        recordException("REPORT", high ? "HIGH" : "MEDIUM",
                ("PRODUCT".equals(type) ? "商品被举报：" : "店铺被举报：") + targetName,
                "原因：" + reason + (detail == null ? "" : "；说明：" + detail),
                type, targetId, shopId);
        notifyShop(shopId, "收到买家举报", "你的" + ("PRODUCT".equals(type) ? "商品" : "店铺")
                + "收到举报，平台已记录并将尽快核查。", type, targetId);
    }

    public PageResult<Map<String, Object>> listReports(String status, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String where = (status == null || status.isBlank()) ? "" : " WHERE r.status = ?";
        Object[] countArgs = where.isEmpty() ? new Object[]{} : new Object[]{status};
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM product_report r" + where, Long.class, countArgs);
        Object[] args = where.isEmpty()
                ? new Object[]{(safePage - 1) * safeSize, safeSize}
                : new Object[]{status, (safePage - 1) * safeSize, safeSize};
        List<Map<String, Object>> list = jdbc.queryForList("""
                SELECT r.id, r.target_type AS targetType, r.target_id AS targetId, r.shop_id AS shopId,
                       s.shop_name AS shopName, r.user_id AS userId, r.reason, r.detail, r.evidence,
                       r.risk_level AS riskLevel, r.status, r.created_at AS createdAt
                FROM product_report r LEFT JOIN shop s ON s.id = r.shop_id
                """ + where + " ORDER BY r.id DESC LIMIT ?, ?", args);
        return new PageResult<>(list, total == null ? 0 : total, safePage, safeSize);
    }

    public void resolveReport(Long adminId, Long id, String action, String remark) {
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM product_report WHERE id = ?", id);
        String targetType = str(row.get("target_type"));
        Long targetId = longOf(row.get("target_id"));
        Long shopId = longOf(row.get("shop_id"));
        String act = action == null ? "REJECT" : action.toUpperCase();
        String status;
        if ("RESTORE".equals(act)) {
            status = "RESTORED";
            if ("PRODUCT".equals(targetType)) restoreProduct(targetId);
            notifyShop(shopId, "举报核查结果", "举报未成立，相关商品已恢复。", targetType, targetId);
        } else if ("DELIST".equals(act)) {
            status = "DELISTED";
            if ("PRODUCT".equals(targetType)) freezeProduct(targetId, "举报成立：" + safeRemark(remark));
            recordViolation(shopId, "REPORT_DELIST", safeRemark(remark), targetId);
        } else {
            status = "REJECTED";
        }
        jdbc.update("UPDATE product_report SET status = ? WHERE id = ?", status, id);
        jdbc.update("""
                UPDATE risk_exception SET status = 'RESOLVED', action = ?, resolution = ?,
                       handled_by = ?, handled_at = NOW()
                WHERE type = 'REPORT' AND target_type = ? AND target_id = ? AND status = 'OPEN'
                """, act, remark, adminId, targetType, targetId);
    }

    // ------------------------------------------------------------------
    // 申诉
    // ------------------------------------------------------------------

    public void submitAppeal(Long userId, Long shopId, String targetType, Long targetId, String reason) {
        shopAccess.requireShopAccess(userId, shopId);
        if (reason == null || reason.trim().length() < 5) {
            throw new BusinessException("请填写至少 5 个字的申诉理由");
        }
        String type = targetType == null ? "SHOP" : targetType.trim().toUpperCase();
        Long target = targetId == null ? shopId : targetId;
        jdbc.update("""
                INSERT INTO merchant_appeal(shop_id, target_type, target_id, reason, status)
                VALUES(?, ?, ?, ?, 'PENDING')
                """, shopId, type, target, reason.trim());
        recordException("APPEAL", "LOW", "商家提交申诉",
                "店铺 " + shopId + " 对 " + type + " " + target + " 提交申诉：" + reason.trim(),
                type, target, shopId);
    }

    public List<Map<String, Object>> listAppeals(String status, Long shopId) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND a.status = ?");
            args.add(status);
        }
        if (shopId != null) {
            where.append(" AND a.shop_id = ?");
            args.add(shopId);
        }
        return jdbc.queryForList("""
                SELECT a.id, a.shop_id AS shopId, s.shop_name AS shopName, a.target_type AS targetType,
                       a.target_id AS targetId, a.reason, a.status, a.result, a.created_at AS createdAt,
                       a.handled_at AS handledAt
                FROM merchant_appeal a LEFT JOIN shop s ON s.id = a.shop_id
                """ + where + " ORDER BY a.id DESC LIMIT 200", args.toArray());
    }

    public void resolveAppeal(Long adminId, Long id, boolean approve, String remark) {
        if (remark == null || remark.isBlank()) throw new BusinessException("请填写申诉处理说明");
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM merchant_appeal WHERE id = ?", id);
        if (!"PENDING".equals(str(row.get("status")))) throw new BusinessException("该申诉已处理");
        String targetType = str(row.get("target_type"));
        Long targetId = longOf(row.get("target_id"));
        Long shopId = longOf(row.get("shop_id"));
        String status = approve ? "APPROVED" : "REJECTED";
        jdbc.update("""
                UPDATE merchant_appeal SET status = ?, result = ?, handled_by = ?, handled_at = NOW() WHERE id = ?
                """, status, remark, adminId, id);
        if (approve) {
            if ("PRODUCT".equals(targetType) && targetId != null) restoreProduct(targetId);
            if ("SHOP".equals(targetType) && shopId != null) {
                Shop shop = shopAccess.requireShop(shopId);
                jdbc.update("UPDATE shop SET status = 'OPEN' WHERE id = ?", shopId);
                logShopStatus(shopId, shop.getStatus(), "OPEN", "申诉通过恢复营业：" + remark, adminId);
            }
        }
        notifyShop(shopId, "申诉处理结果", (approve ? "申诉通过：" : "申诉未通过：") + remark,
                targetType, targetId);
    }

    // ------------------------------------------------------------------
    // 汇总 / 店铺监管详情
    // ------------------------------------------------------------------

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("openExceptions", count("SELECT COUNT(*) FROM risk_exception WHERE status = 'OPEN'"));
        m.put("todayAutoProducts", count("""
                SELECT COUNT(*) FROM product_review_record
                WHERE action = 'AUTO_APPROVE' AND DATE(created_at) = CURDATE()
                """));
        m.put("todayAutoShops", count("""
                SELECT COUNT(*) FROM merchant_application
                WHERE status = 'APPROVED' AND reviewed_by = 0 AND DATE(reviewed_at) = CURDATE()
                """));
        m.put("todayAutoRefunds", count("""
                SELECT COUNT(*) FROM aftersale_log
                WHERE operator_type = 'SYSTEM' AND DATE(created_at) = CURDATE()
                """));
        m.put("todayAutoWithdrawals", count("""
                SELECT COUNT(*) FROM withdrawal_request
                WHERE auto_approved = 1 AND DATE(created_at) = CURDATE()
                """));
        m.put("todayReports", count("SELECT COUNT(*) FROM product_report WHERE DATE(created_at) = CURDATE()"));
        m.put("pendingReports", count("SELECT COUNT(*) FROM product_report WHERE status IN ('PENDING','HIDDEN')"));
        m.put("pendingAppeals", count("SELECT COUNT(*) FROM merchant_appeal WHERE status = 'PENDING'"));
        long auto = count("SELECT COUNT(*) FROM product_review_record WHERE action = 'AUTO_APPROVE' AND DATE(created_at) = CURDATE()")
                + count("SELECT COUNT(*) FROM merchant_application WHERE status = 'APPROVED' AND reviewed_by = 0 AND DATE(reviewed_at) = CURDATE()")
                + count("SELECT COUNT(*) FROM withdrawal_request WHERE auto_approved = 1 AND DATE(created_at) = CURDATE()");
        m.put("autoApprovedToday", auto);
        m.put("aftersaleJobLastRun", config("job.aftersale_timeout.last_run"));
        m.put("stockJobLastRun", config("job.stock_guard.last_run"));
        return m;
    }

    public void markJobRun(String key) {
        try {
            jdbc.update("""
                    INSERT INTO system_config(config_key, config_value, description)
                    VALUES(?, ?, '后台定时任务最近执行时间')
                    ON DUPLICATE KEY UPDATE config_value = VALUES(config_value)
                    """, key, LocalDateTime.now().toString());
        } catch (Exception ignored) { }
    }

    public Map<String, Object> adminShopDetail(Long shopId) {
        List<Map<String, Object>> shops = jdbc.queryForList("""
                SELECT s.id, s.shop_name AS shopName, s.shop_type AS shopType, s.status, s.logo_url AS logoUrl,
                       s.created_at AS createdAt, s.auto_review_enabled AS autoReviewEnabled,
                       s.observation_started_at AS observationStartedAt, s.violation_count AS violationCount,
                       s.listing_limit AS listingLimit, s.qualification_expire_at AS qualificationExpireAt,
                       s.announcement, s.description,
                       m.id AS merchantId, m.merchant_name AS merchantName, m.merchant_type AS merchantType,
                       m.contact_name AS contactName, m.contact_phone AS contactPhone,
                       m.license_no AS licenseNo, m.license_image AS licenseImage, m.status AS merchantStatus,
                       u.username AS ownerUsername
                FROM shop s
                JOIN merchant m ON m.id = s.merchant_id
                LEFT JOIN sys_user u ON u.id = m.user_id
                WHERE s.id = ?
                """, shopId);
        if (shops.isEmpty()) throw new BusinessException("店铺不存在");
        Map<String, Object> data = new LinkedHashMap<>(shops.get(0));
        data.put("productStats", jdbc.queryForMap("""
                SELECT COUNT(*) AS total,
                       SUM(status = 'ON_SALE') AS onSale,
                       SUM(status = 'PENDING_REVIEW') AS pendingReview,
                       SUM(status = 'FROZEN') AS frozen,
                       COALESCE(SUM(sales_count), 0) AS sales
                FROM product_spu WHERE shop_id = ?
                """, shopId));
        data.put("orderStats", jdbc.queryForMap("""
                SELECT COUNT(*) AS total, COALESCE(SUM(payable_amount - refunded_amount), 0) AS gmv
                FROM order_sub WHERE shop_id = ? AND status IN ('PAID','SHIPPED','COMPLETED')
                """, shopId));
        data.put("aftersaleStats", jdbc.queryForMap("""
                SELECT COUNT(*) AS total, SUM(status IN ('PENDING','PLATFORM','RETURNED','WAIT_RETURN')) AS pending
                FROM aftersale WHERE shop_id = ?
                """, shopId));
        data.put("recentProducts", jdbc.queryForList("""
                SELECT id, name, status, approved, sales_count AS salesCount, created_at AS createdAt
                FROM product_spu WHERE shop_id = ? ORDER BY id DESC LIMIT 20
                """, shopId));
        data.put("recentOrders", jdbc.queryForList("""
                SELECT id, sub_order_no AS subOrderNo, status, (payable_amount - refunded_amount) AS payAmount,
                       receiver_name AS receiverName, created_at AS createdAt
                FROM order_sub WHERE shop_id = ? ORDER BY id DESC LIMIT 20
                """, shopId));
        data.put("violations", listViolations(shopId));
        data.put("statusLogs", jdbc.queryForList("""
                SELECT from_status AS fromStatus, to_status AS toStatus, reason, operator_id AS operatorId,
                       created_at AS createdAt
                FROM shop_status_log WHERE shop_id = ? ORDER BY id DESC LIMIT 50
                """, shopId));
        data.put("exceptions", jdbc.queryForList("""
                SELECT id, type, level, title, status, created_at AS createdAt
                FROM risk_exception WHERE shop_id = ? ORDER BY id DESC LIMIT 50
                """, shopId));
        return data;
    }

    // ------------------------------------------------------------------

    private long count(String sql) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class);
            return v == null ? 0 : v;
        } catch (Exception e) {
            return 0;
        }
    }

    private String config(String key) {
        try {
            List<String> list = jdbc.queryForList(
                    "SELECT config_value FROM system_config WHERE config_key = ?", String.class, key);
            return list.isEmpty() ? null : list.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private Long longOf(Object v) {
        if (v == null) return null;
        if (v instanceof Number n) return n.longValue();
        try { return Long.parseLong(v.toString()); } catch (Exception e) { return null; }
    }

    private String str(Object v) {
        return v == null ? null : v.toString();
    }

    private String safeRemark(String remark) {
        return remark == null || remark.isBlank() ? "未填写说明" : remark.trim();
    }
}
