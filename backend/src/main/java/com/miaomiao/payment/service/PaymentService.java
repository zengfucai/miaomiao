package com.miaomiao.payment.service;

import com.miaomiao.cardkey.entity.CardKey;
import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.order.entity.OrderCard;
import com.miaomiao.order.entity.OrderItem;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.order.entity.OrderStatusLog;
import com.miaomiao.order.mapper.OrderCardMapper;
import com.miaomiao.order.mapper.OrderItemMapper;
import com.miaomiao.order.mapper.OrderMainMapper;
import com.miaomiao.order.mapper.OrderStatusLogMapper;
import com.miaomiao.order.mapper.OrderSubMapper;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.payment.entity.PaymentRecord;
import com.miaomiao.payment.mapper.PaymentRecordMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 支付服务：模拟支付（即时成功）、线下转账（提交凭证 → 平台财务审核）、支付成功后的库存确认与卡密发放。
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final int OFFLINE_REVIEW_DAYS = 7;

    private final OrderService orderService;
    private final OrderMainMapper orderMainMapper;
    private final OrderSubMapper orderSubMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final OrderCardMapper orderCardMapper;
    private final PaymentRecordMapper paymentMapper;
    private final InventoryService inventoryService;
    private final CardKeyService cardKeyService;
    private final FulfillmentService fulfillmentService;
    private final FinanceService financeService;
    private final com.miaomiao.operation.service.OperationService operationService;
    private final JdbcTemplate jdbcTemplate;
    private final List<PayService> payServices;

    // ==================================================================
    // 统一支付入口：按渠道分发到 PayService 实现（喵币正式 / 微信支付宝暂未开放）
    // ==================================================================

    @Transactional
    public Map<String, Object> pay(Long userId, Long orderId, String method) {
        String m = method == null ? "WALLET" : method.trim().toUpperCase();
        PayService channel = payServices.stream()
                .filter(s -> s.method().equalsIgnoreCase(m))
                .findFirst()
                .orElseThrow(() -> new BusinessException("不支持的支付方式：" + m));

        OrderMain order = lockOwnedOrder(userId, orderId);
        String status = order.getStatus();
        if ("PAID".equals(status)) {
            throw new BusinessException("订单已支付，请勿重复支付");
        }
        if ("PAYMENT_REVIEW".equals(status)) {
            throw new BusinessException("线下转账凭证已提交，正在等待平台审核，暂不能重复支付");
        }
        if ("CANCELLED".equals(status)) {
            throw new BusinessException("订单已取消，无法支付");
        }
        if (!"PENDING_PAYMENT".equals(status)) {
            throw new BusinessException("当前订单状态不可支付");
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getPayTimeoutAt() != null && now.isAfter(order.getPayTimeoutAt())) {
            throw new BusinessException("订单已超时未支付，请重新下单");
        }
        // 同一订单若已存在成功支付记录，直接拦截，避免重复扣款
        List<PaymentRecord> exists = paymentMapper.listByOrderId(order.getId());
        for (PaymentRecord p : exists) {
            if ("SUCCESS".equals(p.getStatus())) {
                throw new BusinessException("订单已支付，请勿重复支付");
            }
        }

        String paymentNo = orderService.generatePaymentNo();
        PayService.PayResult result = channel.pay(new PayService.PayContext(
                userId, order.getId(), order.getOrderNo(), paymentNo, order.getPayableAmount()));

        PaymentRecord pay = new PaymentRecord();
        pay.setPaymentNo(paymentNo);
        pay.setOrderId(order.getId());
        pay.setOrderNo(order.getOrderNo());
        pay.setUserId(userId);
        pay.setMethod(channel.method());
        pay.setAmount(order.getPayableAmount());
        pay.setStatus("SUCCESS");
        pay.setChannelTxnNo(result.channelTxnNo());
        pay.setRemark(result.remark());
        pay.setPaidAt(now);
        paymentMapper.insert(pay);

        completePayment(order, "PENDING_PAYMENT", channel.method(), now, "BUYER", userId,
                result.remark() != null ? result.remark() : "支付成功");
        return orderService.detailById(orderId);
    }

    // ==================================================================
    // 模拟支付
    // ==================================================================

    @Transactional
    public Map<String, Object> payMock(Long userId, Long orderId) {
        OrderMain order = lockOwnedOrder(userId, orderId);
        String status = order.getStatus();
        if ("PAID".equals(status)) {
            throw new BusinessException("订单已支付，请勿重复支付");
        }
        if ("PAYMENT_REVIEW".equals(status)) {
            throw new BusinessException("线下转账凭证已提交，正在等待平台审核，暂不能重复支付");
        }
        if ("CANCELLED".equals(status)) {
            throw new BusinessException("订单已取消，无法支付");
        }
        if (!"PENDING_PAYMENT".equals(status)) {
            throw new BusinessException("当前订单状态不可支付");
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getPayTimeoutAt() != null && now.isAfter(order.getPayTimeoutAt())) {
            throw new BusinessException("订单已超时未支付，请重新下单");
        }
        PaymentRecord pay = new PaymentRecord();
        pay.setPaymentNo(orderService.generatePaymentNo());
        pay.setOrderId(order.getId());
        pay.setOrderNo(order.getOrderNo());
        pay.setUserId(userId);
        pay.setMethod("MOCK");
        pay.setAmount(order.getPayableAmount());
        pay.setStatus("SUCCESS");
        pay.setChannelTxnNo("MOCK-" + pay.getPaymentNo());
        pay.setRemark("模拟支付（演示环境即时到账）");
        pay.setPaidAt(now);
        paymentMapper.insert(pay);

        completePayment(order, "PENDING_PAYMENT", "MOCK", now, "BUYER", userId, "模拟支付成功");
        return orderService.detailById(orderId);
    }

    // ==================================================================
    // 线下转账：买家提交凭证
    // ==================================================================

    @Transactional
    public Map<String, Object> submitOffline(Long userId, Long orderId, Map<String, Object> body) {
        OrderMain order = lockOwnedOrder(userId, orderId);
        String status = order.getStatus();
        if ("PAYMENT_REVIEW".equals(status)) {
            throw new BusinessException("线下转账凭证已提交，请耐心等待平台财务审核");
        }
        if ("PAID".equals(status)) {
            throw new BusinessException("订单已支付，请勿重复提交");
        }
        if ("CANCELLED".equals(status)) {
            throw new BusinessException("订单已取消，无法支付");
        }
        if (!"PENDING_PAYMENT".equals(status)) {
            throw new BusinessException("当前订单状态不可支付");
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getPayTimeoutAt() != null && now.isAfter(order.getPayTimeoutAt())) {
            throw new BusinessException("订单已超时未支付，请重新下单");
        }
        String transferNo = body == null || body.get("transferNo") == null ? "" : body.get("transferNo").toString().trim();
        String payerName = body == null || body.get("payerName") == null ? "" : body.get("payerName").toString().trim();
        String remark = body == null || body.get("remark") == null ? null : body.get("remark").toString().trim();
        if (transferNo.length() < 4 || transferNo.length() > 80) {
            throw new BusinessException("请填写 4~80 个字符的转账流水号/回单号");
        }
        if (payerName.length() < 2 || payerName.length() > 60) {
            throw new BusinessException("请填写 2~60 个字符的付款人姓名");
        }
        if (remark != null && remark.isEmpty()) remark = null;
        if (remark != null && remark.length() > 200) {
            throw new BusinessException("转账备注不能超过 200 个字符");
        }
        if (body != null && body.get("amount") != null && !body.get("amount").toString().isBlank()) {
            try {
                BigDecimal paid = new BigDecimal(body.get("amount").toString().trim());
                if (paid.compareTo(order.getPayableAmount()) != 0) {
                    throw new BusinessException("转账金额与订单应付金额 ¥" + order.getPayableAmount() + " 不一致");
                }
            } catch (NumberFormatException e) {
                throw new BusinessException("转账金额格式不正确");
            }
        }

        PaymentRecord pay = new PaymentRecord();
        pay.setPaymentNo(orderService.generatePaymentNo());
        pay.setOrderId(order.getId());
        pay.setOrderNo(order.getOrderNo());
        pay.setUserId(userId);
        pay.setMethod("OFFLINE_TRANSFER");
        pay.setAmount(order.getPayableAmount());
        pay.setStatus("PENDING");
        pay.setChannelTxnNo(transferNo);
        pay.setPayerName(payerName);
        pay.setRemark(remark);
        paymentMapper.insert(pay);

        LocalDateTime reviewDeadline = now.plusDays(OFFLINE_REVIEW_DAYS);
        int rows = orderMainMapper.updateStatusToReview(order.getId(), "PENDING_PAYMENT", "PAYMENT_REVIEW",
                "OFFLINE_TRANSFER", reviewDeadline);
        if (rows != 1) {
            throw new BusinessException(409, "订单状态已变更，请刷新后重试");
        }
        orderSubMapper.updateStatusByOrder(order.getId(), "PENDING_PAYMENT", "PAYMENT_REVIEW");
        // 审核期间延长库存预占，避免预占先到期释放
        for (OrderItem item : orderItemMapper.listByOrderId(order.getId())) {
            inventoryService.extendReservationExpire("ORDER_ITEM", item.getId(), reviewDeadline.plusDays(1));
        }
        log(order.getId(), "PENDING_PAYMENT", "PAYMENT_REVIEW", "BUYER", userId,
                "提交线下转账凭证，流水号：" + transferNo + "，付款人：" + payerName);
        return orderService.detailById(orderId);
    }

    // ==================================================================
    // 平台财务：线下转账审核
    // ==================================================================

    public PageResult<PaymentRecord> listOffline(String status, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String st = status == null ? null : status.trim().toUpperCase();
        if (st != null && (st.isEmpty() || "ALL".equals(st))) st = null;
        long total = paymentMapper.countOffline(st);
        List<PaymentRecord> list = paymentMapper.listOffline(st, (p - 1) * s, s);
        return new PageResult<>(list, total, p, s);
    }

    @Transactional
    public Map<String, Object> approveOffline(Long adminId, Long paymentId) {
        PaymentRecord pay = lockOfflinePayment(paymentId);
        OrderMain order = orderMainMapper.findByIdForUpdate(pay.getOrderId());
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        if (!"PAYMENT_REVIEW".equals(order.getStatus())) {
            throw new BusinessException(409, "订单当前状态为「" + OrderService.statusText(order.getStatus()) + "」，无法确认收款");
        }
        LocalDateTime now = LocalDateTime.now();
        if (paymentMapper.markSuccess(paymentId, now, adminId, now, "平台财务确认到账") != 1) {
            throw new BusinessException(409, "支付单状态已变更，请刷新重试");
        }
        completePayment(order, "PAYMENT_REVIEW", "OFFLINE_TRANSFER", now, "PLATFORM", adminId,
                "线下转账审核通过，确认收款");
        return orderService.detailById(order.getId());
    }

    @Transactional
    public Map<String, Object> rejectOffline(Long adminId, Long paymentId, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的驳回原因");
        }
        PaymentRecord pay = lockOfflinePayment(paymentId);
        OrderMain order = orderMainMapper.findByIdForUpdate(pay.getOrderId());
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        if (!"PAYMENT_REVIEW".equals(order.getStatus())) {
            throw new BusinessException(409, "订单当前状态为「" + OrderService.statusText(order.getStatus()) + "」，无法驳回");
        }
        LocalDateTime now = LocalDateTime.now();
        if (paymentMapper.markFailed(paymentId, adminId, now, "平台财务驳回：" + r) != 1) {
            throw new BusinessException(409, "支付单状态已变更，请刷新重试");
        }
        int timeoutMinutes = configInt("order.pay_timeout_minutes", 30);
        LocalDateTime newTimeout = now.plusMinutes(timeoutMinutes);
        if (orderMainMapper.revertReviewToPending(order.getId(), newTimeout) != 1) {
            throw new BusinessException(409, "订单状态已变更，请刷新重试");
        }
        orderSubMapper.updateStatusByOrder(order.getId(), "PAYMENT_REVIEW", "PENDING_PAYMENT");
        for (OrderItem item : orderItemMapper.listByOrderId(order.getId())) {
            inventoryService.extendReservationExpire("ORDER_ITEM", item.getId(), newTimeout.plusMinutes(5));
        }
        log(order.getId(), "PAYMENT_REVIEW", "PENDING_PAYMENT", "PLATFORM", adminId,
                "线下转账审核驳回：" + r + "，请重新支付或联系客服");
        return orderService.detailById(order.getId());
    }

    public Map<String, Object> offlineInfo() {
        Map<String, String> cfg = new LinkedHashMap<>();
        for (String key : List.of("payment.offline_account_name", "payment.offline_bank_name",
                "payment.offline_account_no", "payment.offline_tip")) {
            cfg.put(key, "");
        }
        try {
            jdbcTemplate.query("SELECT config_key, config_value FROM system_config WHERE config_key LIKE 'payment.offline%'",
                    rs -> {
                        cfg.put(rs.getString("config_key"), rs.getString("config_value"));
                    });
        } catch (Exception ignored) {
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("accountName", cfg.get("payment.offline_account_name"));
        m.put("bankName", cfg.get("payment.offline_bank_name"));
        m.put("accountNo", cfg.get("payment.offline_account_no"));
        m.put("tip", cfg.get("payment.offline_tip"));
        return m;
    }

    // ==================================================================
    // 内部
    // ==================================================================

    private OrderMain lockOwnedOrder(Long userId, Long orderId) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        return order;
    }

    private PaymentRecord lockOfflinePayment(Long paymentId) {
        PaymentRecord pay = paymentMapper.findByIdForUpdate(paymentId);
        if (pay == null) {
            throw new BusinessException(404, "支付单不存在");
        }
        if (!"OFFLINE_TRANSFER".equals(pay.getMethod())) {
            throw new BusinessException("该支付单不是线下转账单");
        }
        if (!"PENDING".equals(pay.getStatus())) {
            throw new BusinessException("该支付单已处理，请勿重复操作");
        }
        return pay;
    }

    /**
     * 支付成功收口：子订单转已支付 → 确认库存预占（预占转已售）→ 卡密商品分配卡密 → 总订单已支付 → 状态日志。
     * 任一环节失败整体回滚，保证支付与库存/卡密一致。
     */
    private void completePayment(OrderMain order, String fromStatus, String method, LocalDateTime paidAt,
                                 String operatorType, Long operatorId, String remark) {
        if (orderSubMapper.updateStatusByOrder(order.getId(), fromStatus, "PAID") == 0) {
            throw new BusinessException(409, "子订单状态异常，请刷新后重试");
        }
        List<OrderItem> items = orderItemMapper.listByOrderId(order.getId());
        for (OrderItem item : items) {
            inventoryService.confirmByRef("ORDER_ITEM", item.getId());
            if ("VIRTUAL".equals(item.getProductType()) && "CARD_KEY".equals(item.getVirtualDeliveryType())) {
                if (orderCardMapper.countByOrderItem(item.getId()) > 0) continue;
                List<CardKey> cards = cardKeyService.allocateMany(item.getSkuId(), item.getQuantity(),
                        "ORDER_ITEM", item.getId());
                if (cards.size() < item.getQuantity()) {
                    throw new BusinessException(409, "卡密库存不足，支付未完成，请稍后重试或取消订单");
                }
                for (CardKey ck : cards) {
                    OrderCard oc = new OrderCard();
                    oc.setOrderId(order.getId());
                    oc.setSubOrderId(item.getSubOrderId());
                    oc.setOrderItemId(item.getId());
                    oc.setSkuId(item.getSkuId());
                    oc.setCardKeyId(ck.getId());
                    orderCardMapper.insert(oc);
                }
            }
        }
        // 虚拟商品交付记录（卡密另行落入 order_card，其余虚拟交付写 order_virtual_delivery）
        fulfillmentService.deliverVirtualItems(order, items);
        int rows = orderMainMapper.markPaid(order.getId(), fromStatus, method, paidAt);
        if (rows != 1) {
            throw new BusinessException(409, "订单状态已变更，请刷新后重试");
        }
        log(order.getId(), fromStatus, "PAID", operatorType, operatorId, remark);
        financeService.onOrderPaid(order, items);
        operationService.notify(order.getUserId(), "PAYMENT", "订单支付成功",
                "订单 " + order.getOrderNo() + " 已支付 ¥" + order.getPayableAmount() + "，商家将尽快发货", "ORDER", order.getId());
    }

    private void log(Long orderId, String from, String to, String operatorType, Long operatorId, String remark) {
        OrderStatusLog l = new OrderStatusLog();
        l.setOrderId(orderId);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorType(operatorType);
        l.setOperatorId(operatorId);
        l.setRemark(remark != null && remark.length() > 255 ? remark.substring(0, 255) : remark);
        statusLogMapper.insert(l);
    }

    private int configInt(String key, int def) {
        try {
            String v = jdbcTemplate.queryForObject(
                    "SELECT config_value FROM system_config WHERE config_key = ?", String.class, key);
            return v == null ? def : Integer.parseInt(v.trim());
        } catch (Exception e) {
            return def;
        }
    }
}