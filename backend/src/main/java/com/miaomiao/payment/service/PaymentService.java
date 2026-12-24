package com.miaomiao.payment.service;

import com.miaomiao.cardkey.entity.CardKey;
import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.invoice.service.InvoiceService;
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
import com.miaomiao.operation.service.OperationService;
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
 * 支付服务：统一支付入口与支付成功后的库存确认、卡密发放。
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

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
    private final InvoiceService invoiceService;
    private final OperationService operationService;
    private final List<PayService> payServices;
    private final JdbcTemplate jdbcTemplate;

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
    // 内部
    // ==================================================================

    private OrderMain lockOwnedOrder(Long userId, Long orderId) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        return order;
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
            if ("VIRTUAL".equals(item.getProductType())
                    && ("CARD_KEY".equals(item.getVirtualDeliveryType()) || "REDEEM_CODE".equals(item.getVirtualDeliveryType()))) {
                if (orderCardMapper.countByOrderItem(item.getId()) > 0) continue;
                List<CardKey> cards = cardKeyService.allocateMany(item.getSkuId(), item.getQuantity(),
                        "ORDER_ITEM", item.getId());
                if (cards.size() < item.getQuantity()) {
                    throw new BusinessException(409, "卡密库存不足，支付未完成，请稍后重试或取消订单");
                }
                if (cards.size() > item.getQuantity()) {
                    throw new BusinessException(409, "卡密发放数量异常，支付未完成，请联系平台处理");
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
        for (OrderItem item : items) {
            jdbcTemplate.update("UPDATE product_spu SET sales_count = sales_count + ? WHERE id = ?",
                    item.getQuantity(), item.getSpuId());
        }
        log(order.getId(), fromStatus, "PAID", operatorType, operatorId, remark);
        // 纯虚拟子订单（卡密/兑换码/数字文件/会员）支付即交付完成，不再进入待发货。
        Map<Long, List<OrderItem>> bySub = new LinkedHashMap<>();
        for (OrderItem item : items) bySub.computeIfAbsent(item.getSubOrderId(), k -> new java.util.ArrayList<>()).add(item);
        boolean allVirtualOrder = !items.isEmpty();
        for (Map.Entry<Long, List<OrderItem>> entry : bySub.entrySet()) {
            boolean allVirtual = entry.getValue().stream().allMatch(it -> "VIRTUAL".equals(it.getProductType()));
            if (allVirtual) {
                orderSubMapper.updateStatusById(entry.getKey(), "PAID", "COMPLETED", paidAt);
            } else {
                allVirtualOrder = false;
            }
        }
        if (allVirtualOrder) {
            fulfillmentService.recomputeMainStatus(order.getId(), "SYSTEM", null, "虚拟商品支付成功，已自动交付并完成订单");
        }
        financeService.onOrderPaid(order, items);
        invoiceService.generateForPaidOrder(order);
        operationService.notify(order.getUserId(), "PAYMENT", "订单支付成功",
                allVirtualOrder
                        ? "订单 " + order.getOrderNo() + " 已支付 ¥" + order.getPayableAmount() + "，" + virtualDeliveryNotice(items)
                        : "订单 " + order.getOrderNo() + " 已支付 ¥" + order.getPayableAmount() + "，商家将尽快发货",
                "ORDER", order.getId());
    }

    private String virtualDeliveryNotice(List<OrderItem> items) {
        List<String> types = items.stream()
                .map(OrderItem::getVirtualDeliveryType)
                .filter(t -> t != null && !t.isBlank())
                .distinct()
                .toList();
        String type = types.size() == 1 ? types.get(0) : null;
        if ("CARD_KEY".equals(type)) return "卡密已发放，请到订单详情查看并复制使用";
        if ("REDEEM_CODE".equals(type)) return "兑换码已发放，请到订单详情查看并复制使用";
        if ("MEMBERSHIP".equals(type)) return "会员权益已开通，请到订单详情或账户中查看";
        if ("DIGITAL_FILE".equals(type)) return "数字文件已发放，请到订单详情查看并下载";
        return "虚拟商品已交付，请到订单详情查看";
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

}