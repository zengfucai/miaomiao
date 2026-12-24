package com.miaomiao.order.controller;

import com.miaomiao.aftersale.service.AftersaleService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.payment.service.PaymentService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final PaymentService paymentService;
    private final FulfillmentService fulfillmentService;
    private final AftersaleService aftersaleService;
    private final UserService userService;
    private final JdbcTemplate jdbcTemplate;

    /** 结算预览：按收货地址/地区计算各店铺货款与运费 */
    @PostMapping("/preview")
    public ApiResponse<Map<String, Object>> preview(@RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(orderService.preview(AuthContext.currentUserId(), body));
    }

    /** 提交订单：多店铺拆单、快照、库存预占 */
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(orderService.create(AuthContext.currentUserId(), body));
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                            @RequestParam(required = false) String keyword,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(orderService.listMyOrders(AuthContext.currentUserId(), status, keyword, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id) {
        Map<String, Object> detail = orderService.getDetail(AuthContext.currentUserId(), id);
        attachInvoiceInfo(detail, id);
        return ApiResponse.ok(detail);
    }

    /** 所有返回订单详情的动作都补齐发票数据，避免确认收货/支付后页面回退到“申请开票”入口 */
    private void attachInvoiceInfo(Map<String, Object> detail, Long orderId) {
        if (detail == null) return;
        try {
            Map<String, Object> inv = jdbcTemplate.queryForMap(
                    "SELECT invoice_title AS title, invoice_tax_no AS taxNo, invoice_email AS email, invoice_applied_at AS appliedAt FROM order_main WHERE id = ?", orderId);
            detail.put("invoice", inv);
        } catch (Exception ignored) {
        }
        List<Map<String, Object>> invoices = jdbcTemplate.queryForList("""
                SELECT i.id, i.sub_order_id AS subOrderId, i.shop_id AS shopId, s.shop_name AS shopName,
                       i.title, i.tax_no AS taxNo, i.email, i.amount, i.status,
                       i.invoice_no AS invoiceNo, i.remark,
                       DATE_FORMAT(i.created_at, '%Y-%m-%d %H:%i') AS createdAt,
                       DATE_FORMAT(i.issued_at, '%Y-%m-%d %H:%i') AS issuedAt
                FROM order_invoice i
                LEFT JOIN shop s ON s.id = i.shop_id
                WHERE i.order_id = ? ORDER BY i.id
                """, orderId);
        detail.put("invoiceList", invoices);
        detail.put("invoiceStatus", invoices.isEmpty() ? null
                : (invoices.stream().anyMatch(r -> "ISSUED".equals(String.valueOf(r.get("status")))) ? "ISSUED" : "PENDING"));
    }

    /** 数字文件：仅订单买家本人可申请 5 分钟临时下载令牌，原始存储标识不下发 */
    @GetMapping("/{id}/items/{itemId}/digital-file")
    public ApiResponse<Map<String, Object>> digitalFile(@PathVariable Long id, @PathVariable Long itemId) {
        return ApiResponse.ok(fulfillmentService.createDigitalFileDownload(
                AuthContext.currentUserId(), id, itemId));
    }

    /** 发票查看/下载：返回可打印的发票 HTML，买家可另存为 PDF */
    @GetMapping(value = "/{id}/invoice/{invoiceId}/view", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<byte[]> viewInvoice(@PathVariable Long id, @PathVariable Long invoiceId,
                                              @RequestParam(defaultValue = "0") int download) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT i.id, i.title, i.tax_no AS taxNo, i.email, i.amount, i.status,
                       i.invoice_no AS invoiceNo, i.remark,
                       DATE_FORMAT(i.issued_at, '%Y-%m-%d %H:%i') AS issuedAt,
                       o.order_no AS orderNo, s.shop_name AS shopName
                FROM order_invoice i
                LEFT JOIN order_main o ON o.id = i.order_id
                LEFT JOIN shop s ON s.id = i.shop_id
                WHERE i.id = ? AND i.order_id = ? AND i.buyer_user_id = ?
                """, invoiceId, id, AuthContext.currentUserId());
        if (rows.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Map<String, Object> r = rows.get(0);
        String title = esc(String.valueOf(r.get("title")));
        String taxNo = esc(r.get("taxNo") == null ? "-" : String.valueOf(r.get("taxNo")));
        String invoiceNo = esc(r.get("invoiceNo") == null ? "待商家回填" : String.valueOf(r.get("invoiceNo")));
        String orderNo = esc(String.valueOf(r.get("orderNo")));
        String shopName = esc(String.valueOf(r.get("shopName")));
        String issuedAt = esc(r.get("issuedAt") == null ? "-" : String.valueOf(r.get("issuedAt")));
        String amount = r.get("amount") == null ? "0.00" : String.valueOf(r.get("amount"));
        String status = "ISSUED".equals(String.valueOf(r.get("status"))) ? "已开具" : "待商家开票";
        String html = """
                <!doctype html><html lang="zh-CN"><head><meta charset="UTF-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>电子发票 %s</title>
                <style>
                body{font-family:-apple-system,BlinkMacSystemFont,"Microsoft YaHei",sans-serif;background:#f5f5f5;margin:0;padding:24px;color:#222}
                .bill{max-width:720px;margin:0 auto;background:#fff;border:1px solid #e5e5e5;padding:32px;border-radius:10px}
                h1{font-size:22px;text-align:center;margin:0 0 6px}.sub{text-align:center;color:#888;margin-bottom:24px}
                .row{display:flex;justify-content:space-between;padding:12px 0;border-bottom:1px dashed #eee}
                .row span:first-child{color:#666}.total{font-size:24px;font-weight:700;color:#e54d42;text-align:right;margin:24px 0}
                .tip{color:#999;font-size:12px;line-height:1.7;margin-top:20px}
                .print{display:block;margin:20px auto 0;padding:10px 22px;border:0;border-radius:20px;background:#ff6b35;color:#fff;cursor:pointer}
                @media print{body{background:#fff;padding:0}.bill{border:0}.print{display:none}}
                </style></head><body><div class="bill">
                <h1>电子发票</h1><div class="sub">%s · %s</div>
                <div class="row"><span>发票号</span><strong>%s</strong></div>
                <div class="row"><span>订单号</span><span>%s</span></div>
                <div class="row"><span>店铺</span><span>%s</span></div>
                <div class="row"><span>发票抬头</span><span>%s</span></div>
                <div class="row"><span>税号</span><span>%s</span></div>
                <div class="row"><span>开票状态</span><span>%s</span></div>
                <div class="row"><span>开票时间</span><span>%s</span></div>
                <div class="total">¥%s</div>
                <div class="tip">本页为平台根据订单开票信息生成的发票凭证，可点击下方按钮打印或另存为 PDF。发票真伪以商家实际开具结果为准。</div>
                <button class="print" onclick="window.print()">打印 / 另存为 PDF</button>
                </div></body></html>
                """.formatted(invoiceNo, shopName, status, invoiceNo, orderNo, shopName, title, taxNo, status, issuedAt, amount);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "html", StandardCharsets.UTF_8));
        headers.setContentDisposition(ContentDisposition.builder(download == 1 ? "attachment" : "inline")
                .filename("invoice-" + invoiceNo + ".html", StandardCharsets.UTF_8).build());
        return ResponseEntity.ok().headers(headers).body(html.getBytes(StandardCharsets.UTF_8));
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    @PostMapping("/{id}/invoice")
    public ApiResponse<Void> applyInvoice(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        userService.applyInvoice(AuthContext.currentUserId(), id, body);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Map<String, Object>> cancel(@PathVariable Long id,
                                                   @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(orderService.cancelMyOrder(AuthContext.currentUserId(), id, reason));
    }

    /** 统一支付入口：method=WALLET 喵币支付 / WECHAT 微信支付 / ALIPAY 支付宝支付 */
    @PostMapping("/{id}/pay")
    public ApiResponse<Map<String, Object>> pay(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        String method = body == null || body.get("method") == null ? "WALLET" : body.get("method").toString();
        Map<String, Object> detail = paymentService.pay(AuthContext.currentUserId(), id, method);
        attachInvoiceInfo(detail, id);
        return ApiResponse.ok(detail);
    }

    /** 发货前修改收货地址 */
    @PostMapping("/{id}/address")
    public ApiResponse<Map<String, Object>> updateAddress(@PathVariable Long id,
                                                         @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(orderService.updateReceiverAddress(AuthContext.currentUserId(), id, body));
    }

    /** 买家催发货：提醒商家尽快发货，10 分钟内不可重复催同一订单 */
    @PostMapping("/{id}/urge-shipment")
    public ApiResponse<Map<String, Object>> urgeShipment(@PathVariable Long id,
                                                         @RequestParam(required = false) Long subOrderId) {
        return ApiResponse.ok(orderService.urgeShipment(AuthContext.currentUserId(), id, subOrderId));
    }

    /** 买家确认收货：可不传 subOrderId 一次确认全部已发货子订单 */
    @PostMapping("/{id}/confirm-receipt")
    public ApiResponse<Map<String, Object>> confirmReceipt(@PathVariable Long id,
                                                           @RequestBody(required = false) Map<String, Object> body) {
        Long subOrderId = null;
        if (body != null && body.get("subOrderId") != null) {
            subOrderId = Long.valueOf(body.get("subOrderId").toString());
        }
        Map<String, Object> detail = fulfillmentService.confirmReceipt(AuthContext.currentUserId(), id, subOrderId);
        attachInvoiceInfo(detail, id);
        return ApiResponse.ok(detail);
    }

    /** 买家申请售后：针对订单内某一商品申请仅退款 / 退货退款 / 换货 */
    @PostMapping("/{id}/aftersales")
    public ApiResponse<Map<String, Object>> applyAftersale(@PathVariable Long id,
                                                           @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.apply(AuthContext.currentUserId(), id, body));
    }

    
}