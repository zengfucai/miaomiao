package com.miaomiao.order.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.payment.service.PaymentService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final PaymentService paymentService;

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
        return ApiResponse.ok(orderService.getDetail(AuthContext.currentUserId(), id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Map<String, Object>> cancel(@PathVariable Long id,
                                                   @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
        return ApiResponse.ok(orderService.cancelMyOrder(AuthContext.currentUserId(), id, reason));
    }

    /** 模拟支付：即时成功 */
    @PostMapping("/{id}/pay/mock")
    public ApiResponse<Map<String, Object>> payMock(@PathVariable Long id) {
        return ApiResponse.ok(paymentService.payMock(AuthContext.currentUserId(), id));
    }

    /** 线下转账：提交转账凭证，等待平台财务审核 */
    @PostMapping("/{id}/pay/offline")
    public ApiResponse<Map<String, Object>> payOffline(@PathVariable Long id,
                                                       @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(paymentService.submitOffline(AuthContext.currentUserId(), id, body));
    }
}