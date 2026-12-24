package com.miaomiao.invoice.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 订单发票：买家提交抬头后，支付成功自动按店铺拆单生成开票信息并即时开具电子发票，
 * 订单详情直接展示发票号与查看/下载入口，商家端保留完整开票记录。
 */
@Service
@RequiredArgsConstructor
public class InvoiceService {

    private final JdbcTemplate jdbc;
    private final ShopAccessService shopAccess;
    private final RiskService riskService;

    @Transactional
    public void generateForPaidOrder(OrderMain order) {
        if (order == null) return;
        generate(order.getId(), order.getUserId(), order.getOrderNo(),
                order.getInvoiceTitle(), order.getInvoiceTaxNo(), order.getInvoiceEmail());
    }

    /** 单个子订单发货后开具；跨店订单按店铺分别开票，金额取该子订单实付。 */
    @Transactional
    public void generateForSubOrder(Long subOrderId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT s.id, s.shop_id, s.payable_amount, o.id AS order_id, o.user_id, o.order_no,
                       o.invoice_title, o.invoice_tax_no, o.invoice_email
                FROM order_sub s JOIN order_main o ON o.id = s.order_id
                WHERE s.id = ?
                """, subOrderId);
        if (rows.isEmpty()) return;
        Map<String, Object> r = rows.get(0);
        String title = (String) r.get("invoice_title");
        if (title == null || title.isBlank()) return;
        Long orderId = ((Number) r.get("order_id")).longValue();
        Long shopId = ((Number) r.get("shop_id")).longValue();
        Long buyerId = ((Number) r.get("user_id")).longValue();
        int inserted = jdbc.update("""
                INSERT IGNORE INTO order_invoice(order_id, sub_order_id, shop_id, buyer_user_id,
                                                  title, tax_no, email, amount, status)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
                """, orderId, subOrderId, shopId, buyerId, title,
                r.get("invoice_tax_no"), r.get("invoice_email"), r.get("payable_amount"));
        if (inserted > 0) autoIssue(subOrderId, shopId, buyerId, String.valueOf(r.get("order_no")));
    }

    /** 买家在订单详情补开发票时调用 */
    @Transactional
    public void generateForOrderId(Long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, user_id, order_no, invoice_title, invoice_tax_no, invoice_email
                FROM order_main WHERE id = ?
                """, orderId);
        if (rows.isEmpty()) return;
        Map<String, Object> o = rows.get(0);
        generate(((Number) o.get("id")).longValue(), ((Number) o.get("user_id")).longValue(),
                String.valueOf(o.get("order_no")), (String) o.get("invoice_title"),
                (String) o.get("invoice_tax_no"), (String) o.get("invoice_email"));
    }

    private void generate(Long orderId, Long buyerId, String orderNo,
                          String title, String taxNo, String email) {
        if (title == null || title.isBlank()) return;
        List<Map<String, Object>> subs = jdbc.queryForList("""
                SELECT id, shop_id, payable_amount FROM order_sub
                WHERE order_id = ? AND status IN ('SHIPPED', 'COMPLETED') ORDER BY id
                """, orderId);
        for (Map<String, Object> sub : subs) {
            Long subId = ((Number) sub.get("id")).longValue();
            Long shopId = ((Number) sub.get("shop_id")).longValue();
            int inserted = jdbc.update("""
                    INSERT IGNORE INTO order_invoice(order_id, sub_order_id, shop_id, buyer_user_id,
                                                      title, tax_no, email, amount, status)
                    VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
                    """, orderId, subId, shopId, buyerId, title, taxNo, email, sub.get("payable_amount"));
            if (inserted > 0) {
                autoIssue(subId, shopId, buyerId, orderNo);
            }
        }
    }

    /** 电子发票即时开具：支付成功即生成发票号，买家无需再次申请。 */
    private void autoIssue(Long subOrderId, Long shopId, Long buyerId, String orderNo) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id FROM order_invoice WHERE sub_order_id = ? AND status = 'PENDING'
                """, subOrderId);
        if (rows.isEmpty()) return;
        Long invoiceId = ((Number) rows.get(0).get("id")).longValue();
        String invoiceNo = "FP" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                + String.format("%08d", invoiceId);
        int updated = jdbc.update("""
                UPDATE order_invoice
                SET status = 'ISSUED', invoice_no = ?, remark = '发货后系统自动开具', issued_by = 0, issued_at = NOW()
                WHERE id = ? AND status = 'PENDING'
                """, invoiceNo, invoiceId);
        if (updated == 0) return;
        riskService.notifyShop(shopId, "电子发票已自动开具",
                "订单 " + orderNo + " 的电子发票已由系统自动开具，发票号 " + invoiceNo
                        + "，可在商家端「发票管理」查看记录。",
                "ORDER_INVOICE", invoiceId);
        riskService.notifyUser(buyerId, "电子发票已开具",
                "订单 " + orderNo + " 的电子发票已开具，发票号 " + invoiceNo
                        + "，可在订单详情查看或下载。",
                "ORDER_INVOICE", invoiceId);
    }

    public PageResult<Map<String, Object>> listShop(Long userId, Long shopId, String status, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = status == null ? "" : status.trim().toUpperCase();
        StringBuilder where = new StringBuilder(" WHERE i.shop_id = ? ");
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(shopId);
        if ("PENDING".equals(st) || "ISSUED".equals(st)) {
            where.append(" AND i.status = ? ");
            args.add(st);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM order_invoice i" + where, Long.class, args.toArray());
        args.add(s);
        args.add((p - 1) * s);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT i.id, i.order_id AS orderId, i.sub_order_id AS subOrderId, o.order_no AS orderNo,
                       i.title, i.tax_no AS taxNo, i.email, i.amount, i.status, i.invoice_no AS invoiceNo,
                       i.remark, DATE_FORMAT(i.created_at, '%Y-%m-%d %H:%i') AS createdAt,
                       DATE_FORMAT(i.issued_at, '%Y-%m-%d %H:%i') AS issuedAt
                FROM order_invoice i
                LEFT JOIN order_main o ON o.id = i.order_id
                """ + where + " ORDER BY i.id DESC LIMIT ? OFFSET ?", args.toArray());
        return new PageResult<>(rows, total == null ? 0 : total, p, s);
    }

    @Transactional
    public void issue(Long userId, Long shopId, Long id, String invoiceNo, String remark) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:operate");
        String no = invoiceNo == null ? "" : invoiceNo.trim();
        if (no.isEmpty()) throw new BusinessException("请填写发票号");
        if (no.length() > 80) throw new BusinessException("发票号不能超过 80 个字");
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT i.buyer_user_id, o.order_no FROM order_invoice i
                LEFT JOIN order_main o ON o.id = i.order_id
                WHERE i.id = ? AND i.shop_id = ?
                """, id, shopId);
        if (rows.isEmpty()) throw new BusinessException(404, "开票申请不存在");
        int updated = jdbc.update("""
                UPDATE order_invoice SET status = 'ISSUED', invoice_no = ?, remark = ?, issued_by = ?, issued_at = NOW()
                WHERE id = ? AND shop_id = ?
                """, no, remark == null ? null : remark.trim(), userId, id, shopId);
        if (updated == 0) throw new BusinessException("开票状态已变更，请刷新后重试");
        Long buyerId = ((Number) rows.get(0).get("buyer_user_id")).longValue();
        riskService.notifyUser(buyerId, "发票已开具",
                "订单 " + rows.get(0).get("order_no") + " 的发票已开具，发票号 " + no,
                "ORDER_INVOICE", id);
    }
}
