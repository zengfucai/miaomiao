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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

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
        try {
            Map<String, Object> inv = jdbcTemplate.queryForMap(
                    "SELECT invoice_title AS title, invoice_tax_no AS taxNo, invoice_email AS email, invoice_applied_at AS appliedAt FROM order_main WHERE id = ?", id);
            detail.put("invoice", inv);
        } catch (Exception ignored) {
        }
        return ApiResponse.ok(detail);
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
        return ApiResponse.ok(paymentService.pay(AuthContext.currentUserId(), id, method));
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
        return ApiResponse.ok(fulfillmentService.confirmReceipt(AuthContext.currentUserId(), id, subOrderId));
    }

    /** 买家申请售后：针对订单内某一商品申请仅退款 / 退货退款 / 换货 */
    @PostMapping("/{id}/aftersales")
    public ApiResponse<Map<String, Object>> applyAftersale(@PathVariable Long id,
                                                           @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(aftersaleService.apply(AuthContext.currentUserId(), id, body));
    }

    
}