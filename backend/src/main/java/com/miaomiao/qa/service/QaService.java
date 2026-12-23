package com.miaomiao.qa.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 商品问答：发布不先审，命中敏感词自动隐藏并进入异常清单，管理员事后抽查。
 */
@Service
@RequiredArgsConstructor
public class QaService {

    private final JdbcTemplate jdbc;
    private final ShopAccessService shopAccess;
    private final RiskService riskService;

    public PageResult<Map<String, Object>> listPublic(Long spuId, int page, int size) {
        Map<String, Object> spu;
        try {
            spu = jdbc.queryForMap("SELECT shop_id FROM product_spu WHERE id = ?", spuId);
        } catch (Exception e) {
            throw new BusinessException(404, "商品不存在");
        }
        Long shopId = ((Number) spu.get("shop_id")).longValue();
        Integer shopOpen = jdbc.queryForObject("SELECT COUNT(*) FROM shop WHERE id = ? AND status = 'OPEN'", Integer.class, shopId);
        if (shopOpen == null || shopOpen == 0) {
            throw new BusinessException(400, "店铺暂停营业，暂不能查看商品问答");
        }
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_qa WHERE spu_id = ? AND hidden = 0", Long.class, spuId);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, q.question,
                       CASE WHEN q.answer_hidden = 1 THEN NULL ELSE q.answer END AS answer,
                       q.answer_hidden AS answerHidden,
                       DATE_FORMAT(q.answered_at, '%Y-%m-%d %H:%i') AS answeredAt,
                       DATE_FORMAT(q.created_at, '%Y-%m-%d %H:%i') AS createdAt,
                       COALESCE(NULLIF(u.nickname, ''), CONCAT('买家', RIGHT(u.username, 2))) AS userName
                FROM product_qa q
                LEFT JOIN sys_user u ON u.id = q.user_id
                WHERE q.spu_id = ? AND q.hidden = 0
                ORDER BY q.id DESC LIMIT ? OFFSET ?
                """, spuId, s, (p - 1) * s);
        return new PageResult<>(rows, total == null ? 0 : total, p, s);
    }

    @Transactional
    public Map<String, Object> ask(Long userId, Long spuId, String question) {
        String text = question == null ? "" : question.trim();
        if (text.length() < 5) throw new BusinessException("问题至少填写 5 个字");
        if (text.length() > 500) throw new BusinessException("问题不能超过 500 个字");
        List<Map<String, Object>> spus = jdbc.queryForList("""
                SELECT p.shop_id, p.name, p.status, s.status AS shop_status
                FROM product_spu p JOIN shop s ON s.id = p.shop_id WHERE p.id = ?
                """, spuId);
        if (spus.isEmpty()) throw new BusinessException(404, "商品不存在");
        Map<String, Object> spu = spus.get(0);
        if (!"OPEN".equals(String.valueOf(spu.get("shop_status")))) {
            throw new BusinessException(400, "店铺暂停营业，暂不能提问");
        }
        Long shopId = ((Number) spu.get("shop_id")).longValue();
        String hit = riskService.sensitiveHit(text);
        boolean hidden = hit != null;
        jdbc.update("""
                INSERT INTO product_qa(spu_id, shop_id, user_id, question, hidden)
                VALUES(?, ?, ?, ?, ?)
                """, spuId, shopId, userId, text, hidden ? 1 : 0);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (hidden) {
            riskService.recordException("CONTENT", "MEDIUM", "商品问答命中敏感词",
                    "问题：" + text + "；命中词：" + hit, "PRODUCT_QA", id, shopId);
            return Map.of("id", id, "hidden", true, "message", "问题已提交，命中敏感词已转平台复核");
        }
        riskService.notifyShop(shopId, "收到商品提问",
                "商品「" + spu.get("name") + "」收到新提问，请及时回复", "PRODUCT_QA", id);
        return Map.of("id", id, "hidden", false, "message", "提问已发布");
    }

    public PageResult<Map<String, Object>> listShop(Long userId, Long shopId, String status, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = status == null ? "" : status.trim().toUpperCase();
        StringBuilder where = new StringBuilder(" WHERE q.shop_id = ? ");
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(shopId);
        if ("UNANSWERED".equals(st)) where.append(" AND q.answer IS NULL AND q.hidden = 0 ");
        if ("HIDDEN".equals(st)) where.append(" AND (q.hidden = 1 OR q.answer_hidden = 1) ");
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM product_qa q" + where, Long.class, args.toArray());
        args.add(s);
        args.add((p - 1) * s);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, q.spu_id AS spuId, p.name AS productName, q.question, q.answer,
                       q.hidden, q.answer_hidden AS answerHidden,
                       DATE_FORMAT(q.created_at, '%Y-%m-%d %H:%i') AS createdAt,
                       DATE_FORMAT(q.answered_at, '%Y-%m-%d %H:%i') AS answeredAt,
                       COALESCE(NULLIF(u.nickname, ''), CONCAT('买家', RIGHT(u.username, 2))) AS userName
                FROM product_qa q
                LEFT JOIN product_spu p ON p.id = q.spu_id
                LEFT JOIN sys_user u ON u.id = q.user_id
                """ + where + " ORDER BY q.id DESC LIMIT ? OFFSET ?", args.toArray());
        return new PageResult<>(rows, total == null ? 0 : total, p, s);
    }

    @Transactional
    public void answer(Long userId, Long shopId, Long qaId, String answer) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        String text = answer == null ? "" : answer.trim();
        if (text.length() < 2) throw new BusinessException("回复至少填写 2 个字");
        if (text.length() > 1000) throw new BusinessException("回复不能超过 1000 个字");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT user_id, spu_id FROM product_qa WHERE id = ? AND shop_id = ?", qaId, shopId);
        if (rows.isEmpty()) throw new BusinessException(404, "提问不存在");
        Long buyerId = ((Number) rows.get(0).get("user_id")).longValue();
        Long spuId = ((Number) rows.get(0).get("spu_id")).longValue();
        String hit = riskService.sensitiveHit(text);
        boolean hidden = hit != null;
        jdbc.update("""
                UPDATE product_qa SET answer = ?, answered_by = ?, answered_at = NOW(), answer_hidden = ?
                WHERE id = ? AND shop_id = ?
                """, text, userId, hidden ? 1 : 0, qaId, shopId);
        if (hidden) {
            riskService.recordException("CONTENT", "MEDIUM", "商品问答回复命中敏感词",
                    "回复：" + text + "；命中词：" + hit, "PRODUCT_QA", qaId, shopId);
            return;
        }
        riskService.notifyUser(buyerId, "商家回复了你的提问", text, "PRODUCT_QA", qaId);
        jdbc.update("UPDATE product_qa SET updated_at = updated_at WHERE spu_id = ?", spuId);
    }
}
