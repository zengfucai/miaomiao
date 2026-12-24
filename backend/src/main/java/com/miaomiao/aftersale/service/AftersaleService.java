package com.miaomiao.aftersale.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.aftersale.entity.AfterSale;
import com.miaomiao.aftersale.entity.AfterSaleLog;
import com.miaomiao.aftersale.entity.RefundRecord;
import com.miaomiao.aftersale.mapper.AftersaleMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.config.PlatformConfigService;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.fulfillment.entity.OrderVirtualDelivery;
import com.miaomiao.fulfillment.mapper.FulfillmentMapper;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.order.entity.OrderItem;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.order.entity.OrderStatusLog;
import com.miaomiao.order.entity.OrderSub;
import com.miaomiao.order.mapper.OrderItemMapper;
import com.miaomiao.order.mapper.OrderMainMapper;
import com.miaomiao.order.mapper.OrderStatusLogMapper;
import com.miaomiao.order.mapper.OrderSubMapper;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.shop.service.ShopAccessService;
import com.miaomiao.shipping.service.FreightService;
import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 售后服务：
 *  - 买家申请（仅退款 / 退货退款 / 换货）、撤销、寄回商品、申请平台介入；
 *  - 商家同意/驳回/确认收到退货（退款或换货重发）；
 *  - 平台介入裁定（支持买家退款/换货，或驳回关闭）；
 *  - 退款记录（演示环境模拟原路退回）、库存回补、订单/子订单/明细退款汇总与状态聚合。
 */
@Service
@RequiredArgsConstructor
public class AftersaleService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> ELIGIBLE_SUB_STATUS = Set.of("PAID", "SHIPPED", "COMPLETED");
    private static final Set<String> ACTIVE_STATUS = Set.of("PENDING", "WAIT_RETURN", "RETURNED", "REJECTED", "PLATFORM");

    private final AftersaleMapper mapper;
    private final FulfillmentMapper fulfillmentMapper;
    private final FulfillmentService fulfillmentService;
    private final OrderMainMapper orderMainMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderSubMapper orderSubMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final InventoryService inventoryService;
    private final ShopAccessService shopAccess;
    private final FinanceService financeService;
    private final WalletService walletService;
    private final OperationService operationService;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformConfigService platformConfigService;
    private final FreightService freightService;

    // ==================================================================
    // 买家端
    // ==================================================================

    @Transactional
    public Map<String, Object> apply(Long userId, Long orderId, Map<String, Object> body) {
        OrderMain order = orderMainMapper.findById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        if (!Set.of("PAID", "SHIPPED", "COMPLETED").contains(order.getStatus())) {
            throw new BusinessException("订单当前状态为「" + OrderService.statusText(order.getStatus()) + "」，暂不支持申请售后");
        }
        Long itemId = parseLong(body == null ? null : body.get("orderItemId"), "请选择要申请售后的商品");
        OrderItem item = fulfillmentMapper.lockItem(itemId);
        if (item == null || !item.getOrderId().equals(orderId)) {
            throw new BusinessException(404, "订单商品不存在");
        }
        OrderSub sub = fulfillmentMapper.findSub(item.getSubOrderId());
        if (sub == null || !ELIGIBLE_SUB_STATUS.contains(sub.getStatus())) {
            throw new BusinessException("该商品所在子订单当前状态不支持申请售后");
        }
        String type = normalizeType(body == null ? null : body.get("type"));
        boolean virtual = "VIRTUAL".equals(item.getProductType());
        if (virtual) {
            if ("CARD_KEY".equals(item.getVirtualDeliveryType())) {
                throw new BusinessException("虚拟卡密商品一经发放不支持退换货；如卡密异常请联系店铺客服或平台介入");
            }
            if (!"REFUND_ONLY".equals(type)) {
                throw new BusinessException("虚拟商品不支持退货或换货，仅支持申请仅退款");
            }
        }
        int refundedQty = nz(item.getRefundedQuantity());
        int activeQty = mapper.sumActiveQuantity(itemId);
        int remaining = item.getQuantity() - refundedQty - activeQty;
        if (remaining <= 0) {
            throw new BusinessException("该商品已有进行中的售后申请或已全部申请售后，请先处理完成");
        }
        Integer quantity = item.getQuantity();
        if (body != null && body.get("quantity") != null) {
            quantity = parseInt(body.get("quantity"), "售后数量格式错误");
        }
        if (quantity == null || quantity <= 0 || quantity > remaining) {
            throw new BusinessException("售后数量必须在 1~" + remaining + " 之间");
        }
        String reason = trim(body == null ? null : body.get("reason"));
        String description = trim(body == null ? null : body.get("description"));
        String evidence = trim(body == null ? null : body.get("evidence"));
        if (reason == null || reason.length() < 2 || reason.length() > 100) {
            throw new BusinessException("请填写 2~100 个字符的售后原因");
        }
        if (description != null && description.length() > 500) {
            throw new BusinessException("问题描述不能超过 500 个字符");
        }
        if (evidence != null && evidence.length() > 500) {
            throw new BusinessException("凭证说明不能超过 500 个字符");
        }
        RefundQuote quote = calculateRefundQuote(sub, item, type, quantity, activeQty, refundedQty);
        BigDecimal refundAmount = quote.total();
        BigDecimal freightRefund = quote.freightRefund();
        AfterSale a = new AfterSale();
        a.setAfterSaleNo(generateNo("AS"));
        a.setOrderId(orderId);
        a.setSubOrderId(item.getSubOrderId());
        a.setShopId(item.getShopId());
        a.setOrderItemId(itemId);
        a.setUserId(userId);
        a.setType(type);
        a.setQuantity(quantity);
        a.setRefundAmount(refundAmount);
        a.setFreightRefundAmount(freightRefund);
        a.setReason(reason);
        a.setDescription(description);
        a.setEvidence(evidence);
        a.setStatus("PENDING");
        mapper.insert(a);
        log(a.getId(), null, "PENDING", "BUYER", userId,
                "买家申请" + typeText(type) + "，数量 " + quantity + "，原因：" + reason);
        // 售后纠纷自动冻结该子订单待结算资金，管理员仅处理异常单
        financeService.freezeSettlementForSub(a.getSubOrderId(), "买家申请售后，结算自动冻结");

        // 未发货仅退款：系统直接退，不等商家点同意
        boolean notShipped = nz(item.getShippedQuantity()) == 0 && "PAID".equals(sub.getStatus());
        boolean smallShippedRefund = !notShipped && "REFUND_ONLY".equals(type)
                && refundAmount.compareTo(platformConfigService.getDecimal(PlatformConfigService.AFTERSALE_AUTO_REFUND_LIMIT, "20")) <= 0 && creditNormal(userId);
        if ("REFUND_ONLY".equals(type) && (notShipped || smallShippedRefund)) {
            String why = notShipped ? "系统自动退款：商品未发货，无需商家同意"
                    : "系统自动退款：已发货小额仅退款（≤" + platformConfigService.getDecimal(PlatformConfigService.AFTERSALE_AUTO_REFUND_LIMIT, "20").toPlainString() + " 元）且买家信用正常";
            if (mapper.markRefunded(a.getId(), LocalDateTime.now()) == 1) {
                log(a.getId(), "PENDING", "REFUNDED", "SYSTEM", 0L, why);
                doRefundEffects(a, "SYSTEM", 0L, "REFUND_ONLY", why);
                notifyUser(userId, "退款已自动原路退回",
                        "售后单 " + a.getAfterSaleNo() + " 已由系统自动同意，退款 ¥" + refundAmount.toPlainString()
                                + " 正在原路退回喵币钱包。", "AFTERSALE", a.getId());
                notifyShop(a.getShopId(), "售后已由系统自动退款",
                        "售后单 " + a.getAfterSaleNo() + " 符合自动退款规则，系统已直接退款，无需再处理。",
                        "AFTERSALE", a.getId());
            }
        }
        return findViewById(a.getId());
    }

    public PageResult<Map<String, Object>> listMy(Long userId, String status, int page, int size) {
        applyTimeoutRulesQuietly();
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = normalizeFilter(status);
        long total = mapper.countByUser(userId, st);
        List<Map<String, Object>> list = new ArrayList<>();
        for (AfterSale a : mapper.listByUser(userId, st, (p - 1) * s, s)) {
            list.add(toView(a, false));
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> getMy(Long userId, Long id) {
        applyTimeoutRulesQuietly();
        AfterSale a = mapper.findById(id);
        if (a == null || !a.getUserId().equals(userId)) {
            throw new BusinessException(404, "售后单不存在");
        }
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> cancel(Long userId, Long id) {
        AfterSale a = lockOwned(userId, id);
        if (!Set.of("PENDING", "WAIT_RETURN", "REJECTED").contains(a.getStatus())) {
            throw new BusinessException("当前售后状态为「" + statusText(a.getStatus()) + "」，不可撤销");
        }
        String from = a.getStatus();
        if (mapper.cancelByBuyer(id, userId) != 1) {
            throw new BusinessException(409, "售后状态已变更，请刷新后重试");
        }
        log(id, from, "CANCELLED", "BUYER", userId, "买家撤销售后申请");
        financeService.onAfterSaleClosed(a.getSubOrderId());
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> returnShipment(Long userId, Long id, Map<String, Object> body) {
        AfterSale a = lockOwned(userId, id);
        if (!"WAIT_RETURN".equals(a.getStatus())) {
            throw new BusinessException("当前售后状态为「" + statusText(a.getStatus()) + "」，无需寄回商品");
        }
        String carrier = trim(body == null ? null : body.get("returnCarrier"));
        String trackingNo = trim(body == null ? null : body.get("returnTrackingNo"));
        if (carrier == null || carrier.length() < 2 || carrier.length() > 60) {
            throw new BusinessException("请填写 2~60 个字符的退货物流公司");
        }
        if (trackingNo == null || trackingNo.length() < 4 || trackingNo.length() > 80) {
            throw new BusinessException("请填写 4~80 个字符的退货物流单号");
        }
        if (mapper.markReturnShipped(id, carrier, trackingNo, LocalDateTime.now()) != 1) {
            throw new BusinessException(409, "售后状态已变更，请刷新后重试");
        }
        log(id, "WAIT_RETURN", "RETURNED", "BUYER", userId,
                "买家已寄回商品：" + carrier + " " + trackingNo);
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> applyPlatform(Long userId, Long id, Map<String, Object> body) {
        AfterSale a = lockOwned(userId, id);
        if (!"REJECTED".equals(a.getStatus())) {
            throw new BusinessException("只有被商家驳回的售后单可以申请平台介入");
        }
        String remark = trim(body == null ? null : body.get("reason"));
        if (remark == null || remark.length() < 2 || remark.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的介入说明");
        }
        if (mapper.applyPlatform(id, userId, remark) != 1) {
            throw new BusinessException(409, "售后状态已变更，请刷新后重试");
        }
        log(id, "REJECTED", "PLATFORM", "BUYER", userId, "买家申请平台介入：" + remark);
        return findViewById(id);
    }

    // ==================================================================
    // 商家端
    // ==================================================================

    public PageResult<Map<String, Object>> listByShop(Long userId, Long shopId, String status,
                                                      String keyword, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:aftersale:manage");
        applyTimeoutRulesQuietly();
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = normalizeFilter(status);
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();
        long total = mapper.countByShop(shopId, st, kw);
        List<Map<String, Object>> list = new ArrayList<>();
        for (AfterSale a : mapper.listByShop(shopId, st, kw, (p - 1) * s, s)) {
            list.add(toView(a, false));
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> getShopAfterSale(Long userId, Long shopId, Long id) {
        shopAccess.requireShopPermission(userId, shopId, "shop:aftersale:manage");
        applyTimeoutRulesQuietly();
        AfterSale a = mapper.findById(id);
        if (a == null || !shopId.equals(a.getShopId())) {
            throw new BusinessException(404, "售后单不存在");
        }
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> merchantApprove(Long userId, Long shopId, Long id, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:aftersale:manage");
        AfterSale a = lockShopAfterSale(shopId, id);
        if (!"PENDING".equals(a.getStatus())) {
            throw new BusinessException("售后单当前状态为「" + statusText(a.getStatus()) + "」，不可重复处理");
        }
        String remark = trim(body == null ? null : body.get("remark"));
        if (remark != null && remark.length() > 200) {
            throw new BusinessException("商家备注不能超过 200 个字符");
        }
        if ("REFUND_ONLY".equals(a.getType())) {
            LocalDateTime now = LocalDateTime.now();
            if (mapper.markRefunded(id, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, "PENDING", "REFUNDED", "MERCHANT", userId, "商家同意仅退款" + suffix(remark));
            doRefundEffects(a, "MERCHANT", userId, "REFUND_ONLY", "商家同意仅退款" + suffix(remark));
            financeService.onAfterSaleClosed(a.getSubOrderId());
        } else {
            if (mapper.merchantTransition(id, "PENDING", "WAIT_RETURN", remark) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, "PENDING", "WAIT_RETURN", "MERCHANT", userId,
                    "商家同意" + typeText(a.getType()) + "，请买家寄回商品" + suffix(remark));
        }
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> merchantReject(Long userId, Long shopId, Long id, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:aftersale:manage");
        AfterSale a = lockShopAfterSale(shopId, id);
        if (!"PENDING".equals(a.getStatus())) {
            throw new BusinessException("售后单当前状态为「" + statusText(a.getStatus()) + "」，不可驳回");
        }
        String reason = trim(body == null ? null : body.get("reason"));
        String remark = trim(body == null ? null : body.get("remark"));
        if (reason == null || reason.length() < 2 || reason.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的驳回原因");
        }
        if (mapper.merchantReject(id, reason, remark) != 1) {
            throw new BusinessException(409, "售后状态已变更，请刷新后重试");
        }
        log(id, "PENDING", "REJECTED", "MERCHANT", userId, "商家驳回售后：" + reason);
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> merchantConfirmReturn(Long userId, Long shopId, Long id, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:aftersale:manage");
        AfterSale a = lockShopAfterSale(shopId, id);
        if (!"RETURNED".equals(a.getStatus())) {
            throw new BusinessException("售后单当前状态为「" + statusText(a.getStatus()) + "」，不能确认收货");
        }
        String remark = trim(body == null ? null : body.get("remark"));
        if (remark != null && remark.length() > 200) {
            throw new BusinessException("商家备注不能超过 200 个字符");
        }
        LocalDateTime now = LocalDateTime.now();
        if ("RETURN_REFUND".equals(a.getType())) {
            if (mapper.markRefunded(id, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, "RETURNED", "REFUNDED", "MERCHANT", userId, "商家确认收到退货并同意退款" + suffix(remark));
            doRefundEffects(a, "MERCHANT", userId, "RETURN_REFUND", "商家确认收到退货并退款" + suffix(remark));
        } else if ("EXCHANGE".equals(a.getType())) {
            String carrier = trim(body == null ? null : body.get("exchangeCarrier"));
            String trackingNo = trim(body == null ? null : body.get("exchangeTrackingNo"));
            if (carrier == null || carrier.length() < 2 || carrier.length() > 60) {
                throw new BusinessException("请填写换货寄出的物流公司（2~60 个字符）");
            }
            if (trackingNo == null || trackingNo.length() < 4 || trackingNo.length() > 80) {
                throw new BusinessException("请填写换货寄出的物流单号（4~80 个字符）");
            }
            if (mapper.markExchanged(id, carrier, trackingNo, remark, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, "RETURNED", "EXCHANGED", "MERCHANT", userId,
                    "商家确认收到退货，换货商品已重新寄出：" + carrier + " " + trackingNo + suffix(remark));
            financeService.onAfterSaleClosed(a.getSubOrderId());
        } else {
            throw new BusinessException("当前售后类型无需确认收货");
        }
        return findViewById(id);
    }

    // ==================================================================
    // 平台介入
    // ==================================================================

    public PageResult<Map<String, Object>> adminList(String status, int page, int size) {
        applyTimeoutRulesQuietly();
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String st = normalizeFilter(status);
        long total = mapper.countAll(st);
        List<Map<String, Object>> list = new ArrayList<>();
        for (AfterSale a : mapper.listAll(st, (p - 1) * s, s)) {
            list.add(toView(a, false));
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> adminDetail(Long id) {
        applyTimeoutRulesQuietly();
        if (mapper.findById(id) == null) throw new BusinessException(404, "售后单不存在");
        return findViewById(id);
    }

    @Transactional
    public Map<String, Object> adminResolve(Long adminId, Long id, Map<String, Object> body) {
        AfterSale a = mapper.lockById(id);
        if (a == null) throw new BusinessException(404, "售后单不存在");
        String fromStatus = a.getStatus();
        if (!"PLATFORM".equals(fromStatus)) {
            throw new BusinessException("售后单当前状态为「" + statusText(fromStatus) + "」，仅商家超时未处理、商家拒绝后买家申请介入或系统自动转平台时可裁决；待商家处理阶段平台不得越权退款");
        }
        String result = trim(body == null ? null : body.get("result"));
        result = result == null ? "" : result.toUpperCase();
        if (!"APPROVE".equals(result) && !"REJECT".equals(result)) {
            throw new BusinessException("处理结果只能为 APPROVE（支持买家）或 REJECT（驳回买家）");
        }
        String remark = trim(body == null ? null : body.get("remark"));
        if (remark == null || remark.length() < 2 || remark.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的平台处理说明");
        }
        LocalDateTime now = LocalDateTime.now();
        if ("REJECT".equals(result)) {
            if (mapper.platformResolve(id, "CLOSED", "REJECT", remark, adminId, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, fromStatus, "CLOSED", "PLATFORM", adminId, "平台介入驳回买家申请：" + remark);
            financeService.onAfterSaleClosed(a.getSubOrderId());
        } else if ("EXCHANGE".equals(a.getType())) {
            if (mapper.platformResolve(id, "WAIT_RETURN", "APPROVE", remark, adminId, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, fromStatus, "WAIT_RETURN", "PLATFORM", adminId,
                    "平台介入支持买家换货，请买家寄回商品：" + remark);
        } else {
            if (mapper.platformResolve(id, "REFUNDED", "APPROVE", remark, adminId, now) != 1) {
                throw new BusinessException(409, "售后状态已变更，请刷新后重试");
            }
            log(id, fromStatus, "REFUNDED", "PLATFORM", adminId, "平台介入支持买家退款：" + remark);
            doRefundEffects(a, "PLATFORM", adminId, "PLATFORM", "平台介入裁定退款：" + remark);
            financeService.onAfterSaleClosed(a.getSubOrderId());
        }
        return findViewById(id);
    }

    // ==================================================================
    // 内部：退款落地
    // ==================================================================

    private void doRefundEffects(AfterSale a, String operatorType, Long operatorId, String refundType, String remark) {
        LocalDateTime now = LocalDateTime.now();
        BigDecimal amount = a.getRefundAmount() == null ? BigDecimal.ZERO : a.getRefundAmount();
        RefundRecord rr = new RefundRecord();
        rr.setRefundNo(generateNo("RF"));
        rr.setAfterSaleId(a.getId());
        rr.setOrderId(a.getOrderId());
        rr.setSubOrderId(a.getSubOrderId());
        rr.setUserId(a.getUserId());
        rr.setAmount(amount);
        rr.setType(refundType);
        rr.setChannel("WALLET");
        rr.setStatus("SUCCESS");
        rr.setOperatorType(operatorType);
        rr.setOperatorId(operatorId);
        rr.setRemark(truncate(remark, 250));
        mapper.insertRefund(rr);

        OrderItem item = fulfillmentMapper.lockItem(a.getOrderItemId());
        jdbcTemplate.update("UPDATE product_spu SET sales_count = GREATEST(sales_count - ?, 0) WHERE id = ?", a.getQuantity(), item.getSpuId());
        if (fulfillmentMapper.addRefundedQuantity(item.getId(), a.getQuantity(), amount) != 1) {
            throw new BusinessException(409, "商品可退款数量不足，请刷新后重试");
        }
        if (amount.compareTo(BigDecimal.ZERO) > 0) {
            if (fulfillmentMapper.addSubRefundedAmount(a.getSubOrderId(), amount) != 1
                    || fulfillmentMapper.addMainRefundedAmount(a.getOrderId(), amount) != 1) {
                throw new BusinessException(409, "订单可退款金额不足，请刷新后重试");
            }
            BigDecimal freightRefund = nzDec(a.getFreightRefundAmount());
            if (freightRefund.compareTo(BigDecimal.ZERO) > 0
                    && fulfillmentMapper.addSubRefundedFreight(a.getSubOrderId(), freightRefund) != 1) {
                throw new BusinessException(409, "订单可退运费不足，请刷新后重试");
            }
            // 喵币支付的订单：退款原路退回喵币钱包并记退款流水
            walletService.refundForOrder(a.getOrderId(), a.getUserId(), amount, rr.getRefundNo(),
                    "售后退款入账：" + typeText(a.getType()));
        }
        // 实体商品：未发货的仅退款直接回补可售库存；退货退款在商家确认收到退货后回补
        int shippedBefore = nz(item.getShippedQuantity());
        if ("PHYSICAL".equals(item.getProductType())
                && (shippedBefore == 0 || "RETURN_REFUND".equals(a.getType()))) {
            inventoryService.restoreSold(item.getSkuId(), a.getQuantity(), "AFTERSALE", rr.getId(),
                    "售后退款回补库存（" + typeText(a.getType()) + "）");
        }

        // 若子订单内全部商品数量均已退款，子订单与总订单置为已退款
        OrderItem fresh = fulfillmentMapper.lockItem(item.getId());
        boolean allRefunded = true;
        for (OrderItem it : fulfillmentMapper.listItemsBySub(a.getSubOrderId())) {
            OrderItem cur = it.getId().equals(fresh.getId()) ? fresh : it;
            int rq = nz(cur.getRefundedQuantity());
            if (rq < cur.getQuantity()) {
                allRefunded = false;
                break;
            }
        }
        if (allRefunded) {
            OrderSub sub = fulfillmentMapper.lockSub(a.getSubOrderId());
            if (sub != null && Set.of("PAID", "SHIPPED", "COMPLETED").contains(sub.getStatus())) {
                if (fulfillmentMapper.markSubRefunded(sub.getId(), now) == 1) {
                    logOrder(sub.getOrderId(), sub.getId(), sub.getStatus(), "REFUNDED", operatorType, operatorId,
                            "子订单商品已全部退款");
                }
            }
        }
        fulfillmentService.recomputeMainStatus(a.getOrderId(), operatorType, operatorId, "售后退款完成");
        financeService.onOrderItemRefunded(a.getSubOrderId(), a.getOrderItemId(), operatorType, operatorId, a.getId(), rr.getId());
        // 整单全部退款后释放优惠券（未过期且未使用时可再次使用）
        OrderMain mainAfter = orderMainMapper.findById(a.getOrderId());
        if (mainAfter != null && "REFUNDED".equals(mainAfter.getStatus())) {
            operationService.releaseCouponForOrder(a.getOrderId());
        }
    }

    /** 售后金额统一试算：商品实付分摊 + 按剩余件数重算的运费退款。 */
    public Map<String, Object> previewRefund(Long userId, Map<String, Object> body) {
        Long orderId = parseLong(body == null ? null : body.get("orderId"), "缺少订单");
        Long itemId = parseLong(body == null ? null : body.get("orderItemId"), "请选择要申请售后的商品");
        OrderMain order = orderMainMapper.findById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        if (!Set.of("PAID", "SHIPPED", "COMPLETED").contains(order.getStatus())) {
            throw new BusinessException("订单当前状态暂不支持申请售后");
        }
        OrderItem item = orderItemMapper.findById(itemId);
        if (item == null || !item.getOrderId().equals(orderId)) {
            throw new BusinessException(404, "订单商品不存在");
        }
        OrderSub sub = fulfillmentMapper.findSub(item.getSubOrderId());
        if (sub == null || !ELIGIBLE_SUB_STATUS.contains(sub.getStatus())) {
            throw new BusinessException("该商品所在子订单当前状态不支持申请售后");
        }
        String type = normalizeType(body == null ? null : body.get("type"));
        if ("VIRTUAL".equals(item.getProductType())) {
            if ("CARD_KEY".equals(item.getVirtualDeliveryType())) {
                throw new BusinessException("虚拟卡密商品一经发放不支持退换货");
            }
            if (!"REFUND_ONLY".equals(type)) {
                throw new BusinessException("虚拟商品仅支持申请仅退款");
            }
        }
        int refundedQty = nz(item.getRefundedQuantity());
        int activeQty = mapper.sumActiveQuantity(itemId);
        int remaining = item.getQuantity() - refundedQty - activeQty;
        if (remaining <= 0) throw new BusinessException("该商品已有进行中的售后申请或已全部申请售后");
        int quantity = body != null && body.get("quantity") != null
                ? parseInt(body.get("quantity"), "售后数量格式错误") : remaining;
        if (quantity <= 0 || quantity > remaining) {
            throw new BusinessException("售后数量必须在 1~" + remaining + " 之间");
        }
        RefundQuote quote = calculateRefundQuote(sub, item, type, quantity, activeQty, refundedQty);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("quantity", quantity);
        result.put("goodsRefund", quote.goodsRefund());
        result.put("freightRefund", quote.freightRefund());
        result.put("refundAmount", quote.total());
        return result;
    }

    private RefundQuote calculateRefundQuote(OrderSub sub, OrderItem item, String type, int quantity,
                                             int activeQty, int refundedQty) {
        if ("EXCHANGE".equals(type)) {
            return new RefundQuote(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        }
        // 按优惠券分摊后的商品实付金额计算退款：部分退款按剩余数量比例，退完最后一件时结清剩余实付
        BigDecimal paidCap = nzDec(item.getTotalAmount()).subtract(resolveItemCoupon(item, sub))
                .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal refundedGoods = nzDec(item.getRefundedAmount()).min(paidCap);
        BigDecimal remainingPaid = paidCap.subtract(refundedGoods).max(BigDecimal.ZERO);
        int remainingQty = item.getQuantity() - refundedQty;
        if (remainingQty <= 0) remainingQty = quantity;
        BigDecimal goodsRefund;
        if (quantity >= remainingQty) {
            goodsRefund = remainingPaid.setScale(2, RoundingMode.HALF_UP);
        } else {
            goodsRefund = remainingPaid.multiply(BigDecimal.valueOf(quantity))
                    .divide(BigDecimal.valueOf(remainingQty), 2, RoundingMode.HALF_UP)
                    .min(remainingPaid).setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal freightRefund = calculateFreightRefund(sub, item, quantity, activeQty);
        return new RefundQuote(goodsRefund, freightRefund);
    }

    /**
     * 运费按剩余件数重算：应退运费 = 已付运费 - 剩余商品应收运费 - 已退运费。
     * 这样 2 件首件 5 续件 2 退 1 件时，剩余 1 件应收 5，退 2。
     */
    private BigDecimal calculateFreightRefund(OrderSub sub, OrderItem target, int quantity, int activeQty) {
        BigDecimal paid = nzDec(sub.getFreightAmount());
        if (paid.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<OrderItem> items = orderItemMapper.listBySubOrderId(sub.getId());
        Map<Long, Integer> remainingByItem = new LinkedHashMap<>();
        for (OrderItem it : items) {
            int rem = it.getId().equals(target.getId())
                    ? Math.max(0, it.getQuantity() - nz(it.getRefundedQuantity()) - activeQty - quantity)
                    : Math.max(0, it.getQuantity() - nz(it.getRefundedQuantity()) - activeQtyFor(it.getId()));
            remainingByItem.put(it.getId(), rem);
        }
        BigDecimal remainingFreight = estimateRemainingFreight(sub, items, remainingByItem);
        BigDecimal already = nzDec(sub.getRefundedFreightAmount());
        BigDecimal refund = paid.subtract(remainingFreight).subtract(already)
                .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return refund.min(paid.subtract(already).max(BigDecimal.ZERO)).setScale(2, RoundingMode.HALF_UP);
    }

    private int activeQtyFor(Long itemId) {
        return mapper.sumActiveQuantity(itemId);
    }

    private BigDecimal estimateRemainingFreight(OrderSub sub, List<OrderItem> items,
                                                Map<Long, Integer> remainingByItem) {
        Map<Long, long[]> pieces = new LinkedHashMap<>();
        Map<Long, long[]> weights = new LinkedHashMap<>();
        Map<Long, BigDecimal> amounts = new LinkedHashMap<>();
        long totalPhysical = 0;
        long remainingPhysical = 0;
        for (OrderItem it : items) {
            if (!"PHYSICAL".equals(it.getProductType())) continue;
            totalPhysical += Math.max(0, it.getQuantity());
            int rem = remainingByItem.getOrDefault(it.getId(), 0);
            remainingPhysical += Math.max(0, rem);
            if (rem <= 0) continue;
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT freight_template_id AS tpl, weight_grams AS weight FROM product_spu WHERE id = ?",
                    it.getSpuId());
            if (rows.isEmpty()) return proportionalFreight(sub, remainingPhysical, totalPhysical);
            Object tplObj = rows.get(0).get("tpl");
            if (tplObj == null) return proportionalFreight(sub, remainingPhysical, totalPhysical);
            Long tplId = ((Number) tplObj).longValue();
            long weight = rows.get(0).get("weight") == null ? 0 : ((Number) rows.get(0).get("weight")).longValue();
            pieces.computeIfAbsent(tplId, k -> new long[1])[0] += rem;
            weights.computeIfAbsent(tplId, k -> new long[1])[0] += rem * weight;
            amounts.merge(tplId, nzDec(it.getUnitPrice()).multiply(BigDecimal.valueOf(rem)), BigDecimal::add);
        }
        if (remainingPhysical <= 0) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = BigDecimal.ZERO;
        try {
            for (Long tplId : amounts.keySet()) {
                total = total.add(freightService.calculate(tplId, sub.getReceiverRegion(),
                        (int) pieces.get(tplId)[0], (int) weights.get(tplId)[0], amounts.get(tplId)));
            }
        } catch (RuntimeException e) {
            return proportionalFreight(sub, remainingPhysical, totalPhysical);
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal proportionalFreight(OrderSub sub, long remainingPhysical, long totalPhysical) {
        if (totalPhysical <= 0 || remainingPhysical <= 0) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return nzDec(sub.getFreightAmount()).multiply(BigDecimal.valueOf(remainingPhysical))
                .divide(BigDecimal.valueOf(totalPhysical), 2, RoundingMode.HALF_UP);
    }

    private record RefundQuote(BigDecimal goodsRefund, BigDecimal freightRefund) {
        BigDecimal total() {
            return goodsRefund.add(freightRefund).setScale(2, RoundingMode.HALF_UP);
        }
    }

    // ==================================================================
    // 内部：视图 / 工具
    // ==================================================================

    private Map<String, Object> findViewById(Long id) {
        AfterSale a = mapper.findViewById(id);
        if (a == null) throw new BusinessException(404, "售后单不存在");
        return toView(a, true);
    }

    private Map<String, Object> toView(AfterSale a, boolean withDetail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("afterSaleNo", a.getAfterSaleNo());
        m.put("orderId", a.getOrderId());
        m.put("orderNo", a.getOrderNo());
        m.put("subOrderId", a.getSubOrderId());
        m.put("shopId", a.getShopId());
        m.put("shopName", a.getShopName());
        m.put("orderItemId", a.getOrderItemId());
        m.put("userId", a.getUserId());
        m.put("buyerName", a.getBuyerName());
        m.put("spuName", a.getSpuName());
        m.put("skuCode", a.getSkuCode());
        m.put("spec", parseSpec(a.getSpecJson()));
        m.put("imageUrl", a.getImageUrl());
        m.put("unitPrice", a.getUnitPrice());
        m.put("productType", a.getProductType());
        m.put("virtualDeliveryType", a.getVirtualDeliveryType());
        m.put("type", a.getType());
        m.put("typeText", typeText(a.getType()));
        m.put("quantity", a.getQuantity());
        m.put("refundAmount", a.getRefundAmount());
        m.put("freightRefundAmount", a.getFreightRefundAmount());
        m.put("reason", a.getReason());
        m.put("description", a.getDescription());
        m.put("evidence", a.getEvidence());
        m.put("status", a.getStatus());
        m.put("statusText", statusText(a.getStatus()));
        m.put("merchantRemark", a.getMerchantRemark());
        m.put("rejectReason", a.getRejectReason());
        m.put("returnCarrier", a.getReturnCarrier());
        m.put("returnTrackingNo", a.getReturnTrackingNo());
        m.put("returnShippedAt", a.getReturnShippedAt());
        m.put("exchangeCarrier", a.getExchangeCarrier());
        m.put("exchangeTrackingNo", a.getExchangeTrackingNo());
        m.put("exchangeShippedAt", a.getExchangeShippedAt());
        m.put("platformResult", a.getPlatformResult());
        m.put("platformRemark", a.getPlatformRemark());
        m.put("platformTime", a.getPlatformTime());
        m.put("completedAt", a.getCompletedAt());
        m.put("createdAt", a.getCreatedAt());
        m.put("updatedAt", a.getUpdatedAt());
        if (a.getCreatedAt() != null) {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime merchantDeadline = a.getCreatedAt().plusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48));
            LocalDateTime platformBase = a.getPlatformTime() != null ? a.getPlatformTime() : merchantDeadline;
            LocalDateTime platformDeadline = platformBase.plusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48));
            m.put("timeoutHours", platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48));
            m.put("merchantTimeoutHours", platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48));
            m.put("platformTimeoutHours", platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48));
            m.put("merchantDeadline", merchantDeadline);
            m.put("platformDeadline", platformDeadline);
            m.put("timedOut", "PENDING".equals(a.getStatus()) && merchantDeadline.isBefore(now));
            LocalDateTime activeDeadline = "PLATFORM".equals(a.getStatus()) ? platformDeadline
                    : ("PENDING".equals(a.getStatus()) ? merchantDeadline : null);
            m.put("remainingSeconds", activeDeadline == null ? null
                    : Math.max(0, java.time.Duration.between(now, activeDeadline).getSeconds()));
            m.put("overdue", activeDeadline != null && activeDeadline.isBefore(now));
        }
        if (withDetail) {
            List<Map<String, Object>> logs = new ArrayList<>();
            for (AfterSaleLog l : mapper.listLogs(a.getId())) {
                Map<String, Object> lm = new LinkedHashMap<>();
                lm.put("id", l.getId());
                lm.put("fromStatus", l.getFromStatus());
                lm.put("fromStatusText", l.getFromStatus() == null ? null : statusText(l.getFromStatus()));
                lm.put("toStatus", l.getToStatus());
                lm.put("toStatusText", statusText(l.getToStatus()));
                lm.put("operatorType", l.getOperatorType());
                lm.put("operatorTypeText", operatorText(l.getOperatorType()));
                lm.put("remark", l.getRemark());
                lm.put("createdAt", l.getCreatedAt());
                logs.add(lm);
            }
            m.put("logs", logs);
            List<Map<String, Object>> refunds = new ArrayList<>();
            for (RefundRecord r : mapper.listRefundsByAfterSale(a.getId())) {
                Map<String, Object> rm = new LinkedHashMap<>();
                rm.put("id", r.getId());
                rm.put("refundNo", r.getRefundNo());
                rm.put("amount", r.getAmount());
                rm.put("type", r.getType());
                rm.put("channel", r.getChannel());
                rm.put("status", r.getStatus());
                rm.put("remark", r.getRemark());
                rm.put("createdAt", r.getCreatedAt());
                refunds.add(rm);
            }
            m.put("refunds", refunds);
        }
        return m;
    }

    private AfterSale lockOwned(Long userId, Long id) {
        AfterSale a = mapper.lockById(id);
        if (a == null || !a.getUserId().equals(userId)) {
            throw new BusinessException(404, "售后单不存在");
        }
        return a;
    }

    private AfterSale lockShopAfterSale(Long shopId, Long id) {
        AfterSale a = mapper.lockById(id);
        if (a == null || !shopId.equals(a.getShopId())) {
            throw new BusinessException(404, "售后单不存在");
        }
        return a;
    }

    private void log(Long afterSaleId, String from, String to, String opType, Long opId, String remark) {
        AfterSaleLog l = new AfterSaleLog();
        l.setAfterSaleId(afterSaleId);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorType(opType);
        l.setOperatorId(opId);
        l.setRemark(truncate(remark, 255));
        mapper.insertLog(l);
    }

    private void logOrder(Long orderId, Long subId, String from, String to, String opType, Long opId, String remark) {
        OrderStatusLog l = new OrderStatusLog();
        l.setOrderId(orderId);
        l.setSubOrderId(subId);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorType(opType);
        l.setOperatorId(opId);
        l.setRemark(truncate(remark, 255));
        statusLogMapper.insert(l);
    }

    /** 查询前先执行超时判定，避免定时任务未到时列表一直显示待商家处理 */
    private void applyTimeoutRulesQuietly() {
        try {
            autoHandleTimeout();
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(AftersaleService.class)
                    .warn("售后超时判定失败，列表继续返回", e);
        }
    }

    /** 售后超时自动处理：各环节时限读系统配置；查询列表时也会即时判定 */
    @Scheduled(fixedDelay = 300_000, initialDelay = 30_000)
    @Transactional
    public void autoHandleTimeout() {
        LocalDateTime now = LocalDateTime.now();
        List<Long> pendingIds = jdbcTemplate.queryForList("""
                SELECT id FROM aftersale WHERE status = 'PENDING' AND created_at < ?
                """, Long.class, now.minusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48)));
        for (Long id : pendingIds) {
            AfterSale a = mapper.lockById(id);
            if (a == null || !"PENDING".equals(a.getStatus())) continue;
            if (mapper.merchantTimeoutToPlatform(id, "商家超时未处理，系统自动转平台介入", now) == 1) {
                log(id, "PENDING", "PLATFORM", "SYSTEM", 0L,
                        "商家超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48) + " 小时未处理，系统自动转平台裁决");
                notifyShop(a.getShopId(), "售后超时已转平台",
                        "售后单 " + a.getAfterSaleNo() + " 超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_MERCHANT_TIMEOUT_HOURS, 48) + " 小时未处理，已自动转平台介入。",
                        "AFTERSALE", id);
                notifyUser(a.getUserId(), "售后已转平台介入",
                        "商家超时未处理，平台已接手售后单 " + a.getAfterSaleNo() + "。", "AFTERSALE", id);
            }
        }
        List<Long> platformIds = jdbcTemplate.queryForList("""
                SELECT id FROM aftersale WHERE status = 'PLATFORM' AND platform_time IS NOT NULL
                  AND platform_time < ?
                """, Long.class, now.minusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48)));
        for (Long id : platformIds) {
            AfterSale a = mapper.lockById(id);
            if (a == null || !"PLATFORM".equals(a.getStatus())) continue;
            String why = "平台超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48) + " 小时未裁决，系统自动支持买家";
            if ("EXCHANGE".equals(a.getType())) {
                String exchangeWhy = why + "换货，请按商家地址寄回商品";
                if (mapper.platformResolve(id, "WAIT_RETURN", "APPROVE", exchangeWhy, 0L, now) == 1) {
                    log(id, "PLATFORM", "WAIT_RETURN", "SYSTEM", 0L, exchangeWhy);
                    notifyUser(a.getUserId(), "平台超时支持换货", "售后单 " + a.getAfterSaleNo() + " 已自动通过换货，请寄回商品。", "AFTERSALE", id);
                    notifyShop(a.getShopId(), "换货超时自动通过", "售后单 " + a.getAfterSaleNo() + " 平台超时未裁决，已自动通过换货。", "AFTERSALE", id);
                }
            } else {
                String refundWhy = why + "退款";
                if (mapper.platformResolve(id, "REFUNDED", "APPROVE", refundWhy, 0L, now) == 1) {
                    log(id, "PLATFORM", "REFUNDED", "SYSTEM", 0L, refundWhy);
                    doRefundEffects(a, "SYSTEM", 0L, "PLATFORM", "平台超时自动退款");
                    notifyUser(a.getUserId(), "平台超时自动退款", "售后单 " + a.getAfterSaleNo() + " 已自动退款。", "AFTERSALE", id);
                }
            }
        }
        List<Long> returnedIds = jdbcTemplate.queryForList("""
                SELECT id FROM aftersale
                WHERE status = 'RETURNED' AND type = 'RETURN_REFUND'
                  AND return_shipped_at IS NOT NULL AND return_shipped_at < ?
                """, Long.class, now.minusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_RETURN_TIMEOUT_HOURS, 48)));
        for (Long id : returnedIds) {
            AfterSale a = mapper.lockById(id);
            if (a == null || !"RETURNED".equals(a.getStatus())) continue;
            String why = "退货寄出后超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_RETURN_TIMEOUT_HOURS, 48) + " 小时商家未处理，系统自动退款";
            if (mapper.markRefunded(id, now) == 1) {
                log(id, "RETURNED", "REFUNDED", "SYSTEM", 0L, why);
                doRefundEffects(a, "SYSTEM", 0L, "RETURN_REFUND", "退货签收超时自动退款");
                notifyUser(a.getUserId(), "退货超时已自动退款", "售后单 " + a.getAfterSaleNo() + " 已自动退款。", "AFTERSALE", id);
                notifyShop(a.getShopId(), "退货超时已自动退款",
                        "售后单 " + a.getAfterSaleNo() + " 退货寄出后超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_RETURN_TIMEOUT_HOURS, 48) + " 小时未处理，系统已自动退款。",
                        "AFTERSALE", id);
            }
        }
        // 商家驳回后买家未在配置时限内申请平台介入自动关闭；待退货超过配置天数未寄出自动关闭
        List<Long> rejectedIds = jdbcTemplate.queryForList(
                "SELECT id FROM aftersale WHERE status = 'REJECTED' AND updated_at < ?",
                Long.class, now.minusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48)));
        for (Long id : rejectedIds) {
            AfterSale a = mapper.lockById(id);
            if (a == null || !"REJECTED".equals(a.getStatus())) continue;
            if (mapper.closeByTimeout(id, "REJECTED", now.minusHours(platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48)),
                    "商家驳回后超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48) + " 小时买家未申请平台介入，系统自动关闭") == 1) {
                log(id, "REJECTED", "CANCELLED", "SYSTEM", 0L, "驳回后超时自动关闭");
                notifyUser(a.getUserId(), "售后已自动关闭",
                        "售后单 " + a.getAfterSaleNo() + " 商家驳回后 "
                                + platformConfigService.getInt(PlatformConfigService.AFTERSALE_PLATFORM_TIMEOUT_HOURS, 48)
                                + " 小时内未申请平台介入，已自动关闭。", "AFTERSALE", id);
            }
        }
        List<Long> waitReturnIds = jdbcTemplate.queryForList(
                "SELECT id FROM aftersale WHERE status = 'WAIT_RETURN' AND updated_at < ?",
                Long.class, now.minusDays(platformConfigService.getInt(PlatformConfigService.AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, 7)));
        for (Long id : waitReturnIds) {
            AfterSale a = mapper.lockById(id);
            if (a == null || !"WAIT_RETURN".equals(a.getStatus())) continue;
            if (mapper.closeByTimeout(id, "WAIT_RETURN", now.minusDays(platformConfigService.getInt(PlatformConfigService.AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, 7)),
                    "待买家退货超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, 7) + " 天未寄出，系统自动关闭") == 1) {
                log(id, "WAIT_RETURN", "CANCELLED", "SYSTEM", 0L, "待退货超时自动关闭");
                notifyUser(a.getUserId(), "售后已自动关闭",
                        "售后单 " + a.getAfterSaleNo() + " 超过 " + platformConfigService.getInt(PlatformConfigService.AFTERSALE_WAIT_RETURN_TIMEOUT_DAYS, 7) + " 天未寄回商品，已自动关闭。", "AFTERSALE", id);
            }
        }
        try {
            jdbcTemplate.update("""
                    INSERT INTO system_config(config_key, config_value, description)
                    VALUES('job.aftersale_timeout.last_run', ?, '售后超时任务最近执行时间')
                    ON DUPLICATE KEY UPDATE config_value = VALUES(config_value)
                    """, now.toString());
        } catch (Exception ignored) { }
    }

    /** 已发货小额仅退款自动通过前的简化信用判断：注册满 7 天、近 30 天退款不超过 5 次 */
    private boolean creditNormal(Long userId) {
        try {
            Integer days = jdbcTemplate.queryForObject(
                    "SELECT TIMESTAMPDIFF(DAY, created_at, NOW()) FROM sys_user WHERE id = ?", Integer.class, userId);
            if (days == null || days < 7) return false;
            Integer refunds = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM aftersale
                    WHERE user_id = ? AND status = 'REFUNDED' AND created_at >= DATE_SUB(NOW(), INTERVAL 30 DAY)
                    """, Integer.class, userId);
            return refunds == null || refunds <= 5;
        } catch (Exception e) {
            return false;
        }
    }

    private void notifyUser(Long userId, String title, String content, String bizType, Long bizId) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                    VALUES(?, 'SYSTEM', ?, ?, ?, ?)
                    """, userId, title, content, bizType, bizId);
        } catch (Exception ignored) { }
    }

    private void notifyShop(Long shopId, String title, String content, String bizType, Long bizId) {
        try {
            List<Long> ids = jdbcTemplate.queryForList("""
                    SELECT m.user_id FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?
                    """, Long.class, shopId);
            for (Long uid : ids) notifyUser(uid, title, content, bizType, bizId);
        } catch (Exception ignored) { }
    }

    public String generateNo(String prefix) {
        for (int i = 0; i < 5; i++) {
            String no = prefix + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
            if (prefix.equals("AS")) {
                // 售后单号冲突概率极低，数据库唯一键兜底
                return no;
            }
            return no;
        }
        throw new BusinessException(500, "单号生成失败，请重试");
    }

    private String normalizeType(Object raw) {
        String t = raw == null ? "" : raw.toString().trim().toUpperCase();
        return switch (t) {
            case "REFUND_ONLY", "RETURN_REFUND", "EXCHANGE" -> t;
            default -> throw new BusinessException("售后类型只能为仅退款(REFUND_ONLY)、退货退款(RETURN_REFUND)或换货(EXCHANGE)");
        };
    }

    private String normalizeFilter(String status) {
        if (status == null) return null;
        String st = status.trim().toUpperCase();
        return st.isEmpty() || "ALL".equals(st) ? null : st;
    }

    private Map<String, Object> parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String trim(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private String suffix(String remark) {
        return remark == null ? "" : "（" + remark + "）";
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private Long parseLong(Object v, String message) {
        if (v == null) throw new BusinessException(message);
        try {
            return Long.valueOf(v.toString());
        } catch (Exception e) {
            throw new BusinessException(message);
        }
    }

    private Integer parseInt(Object v, String message) {
        if (v == null) throw new BusinessException(message);
        try {
            return Integer.valueOf(v.toString());
        } catch (Exception e) {
            throw new BusinessException(message);
        }
    }

    private BigDecimal resolveItemCoupon(OrderItem item, OrderSub sub) {
        BigDecimal stored = nzDec(item.getCouponAmount());
        if (stored.signum() > 0) return stored;
        if (sub == null) return BigDecimal.ZERO;
        BigDecimal subCoupon = nzDec(sub.getCouponAmount());
        BigDecimal goods = nzDec(sub.getGoodsAmount());
        BigDecimal total = nzDec(item.getTotalAmount());
        if (subCoupon.signum() <= 0 || goods.signum() <= 0 || total.signum() <= 0) return BigDecimal.ZERO;
        return subCoupon.multiply(total).divide(goods, 2, RoundingMode.HALF_UP).min(total).max(BigDecimal.ZERO);
    }

    private BigDecimal nzDec(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private int nz(Integer v) {
        return v == null ? 0 : v;
    }

    public static String statusText(String status) {
        if (status == null) return "";
        return switch (status) {
            case "PENDING" -> "待商家处理";
            case "WAIT_RETURN" -> "待买家退货";
            case "RETURNED" -> "待商家收货";
            case "REFUNDED" -> "已退款";
            case "EXCHANGED" -> "换货已寄出";
            case "REJECTED" -> "商家已驳回";
            case "PLATFORM" -> "平台介入中";
            case "CLOSED" -> "已关闭";
            case "CANCELLED" -> "已撤销";
            default -> status;
        };
    }

    public static String typeText(String type) {
        if (type == null) return "";
        return switch (type) {
            case "REFUND_ONLY" -> "仅退款";
            case "RETURN_REFUND" -> "退货退款";
            case "EXCHANGE" -> "换货";
            default -> type;
        };
    }

    private String operatorText(String type) {
        if (type == null) return "";
        return switch (type) {
            case "BUYER" -> "买家";
            case "MERCHANT" -> "商家";
            case "PLATFORM" -> "平台";
            case "SYSTEM" -> "系统";
            default -> type;
        };
    }
}