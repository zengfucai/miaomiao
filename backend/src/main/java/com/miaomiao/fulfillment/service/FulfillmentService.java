package com.miaomiao.fulfillment.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.PrivacyMask;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.invoice.service.InvoiceService;
import com.miaomiao.fulfillment.entity.*;
import com.miaomiao.fulfillment.mapper.FulfillmentMapper;
import com.miaomiao.order.entity.OrderItem;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.order.entity.OrderStatusLog;
import com.miaomiao.order.entity.OrderSub;
import com.miaomiao.order.mapper.OrderMainMapper;
import com.miaomiao.order.mapper.OrderStatusLogMapper;
import com.miaomiao.order.mapper.OrderSubMapper;
import com.miaomiao.order.service.OrderService;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 履约服务：商家多包裹发货、物流轨迹、虚拟商品交付记录、买家确认收货、自动确认收货。
 */
@Service
@RequiredArgsConstructor
public class FulfillmentService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FulfillmentMapper fulfillmentMapper;
    private final OrderMainMapper orderMainMapper;
    private final OrderSubMapper orderSubMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final ShopAccessService shopAccess;
    private final OrderService orderService;
    private final FinanceService financeService;
    private final InvoiceService invoiceService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    // ==================================================================
    // 商家：子订单列表 / 详情 / 发货
    // ==================================================================

    public PageResult<Map<String, Object>> listShopSubOrders(Long userId, Long shopId, String status,
                                                             String keyword, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:order:manage");
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = normalizeFilter(status);
        String kw = keyword == null || keyword.trim().isEmpty() ? null : keyword.trim();
        long total = fulfillmentMapper.countShopSubOrders(shopId, st, kw);
        List<OrderSub> rows = fulfillmentMapper.listShopSubOrders(shopId, st, kw, (p - 1) * s, s);
        List<Map<String, Object>> list = new ArrayList<>();
        for (OrderSub sub : rows) {
            list.add(buildSubView(sub));
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> getShopSubOrder(Long userId, Long shopId, Long subId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:order:manage");
        OrderSub sub = fulfillmentMapper.findSub(subId);
        if (sub == null || !shopId.equals(sub.getShopId())) {
            throw new BusinessException(404, "子订单不存在");
        }
        return buildSubView(sub);
    }

    @Transactional
    public Map<String, Object> ship(Long userId, Long shopId, Long subId, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:ship:manage");
        OrderSub sub = fulfillmentMapper.lockSub(subId);
        if (sub == null || !shopId.equals(sub.getShopId())) {
            throw new BusinessException(404, "子订单不存在");
        }
        String status = sub.getStatus();
        if ("COMPLETED".equals(status)) {
            throw new BusinessException("订单已确认收货完成，不能继续发货");
        }
        if ("REFUNDED".equals(status)) {
            throw new BusinessException("订单已全额退款，不能发货");
        }
        if ("CANCELLED".equals(status)) {
            throw new BusinessException("订单已取消，不能发货");
        }
        if (!"PAID".equals(status) && !"SHIPPED".equals(status)) {
            throw new BusinessException("订单当前状态为「" + orderSubStatusText(status) + "」，暂不能发货");
        }
        String carrier = str(body, "carrier");
        String trackingNo = str(body, "trackingNo");
        String remark = str(body, "remark");
        if (carrier == null || carrier.length() < 2 || carrier.length() > 60) {
            throw new BusinessException("请填写 2~60 个字符的物流公司名称");
        }
        if (trackingNo == null || trackingNo.length() < 4 || trackingNo.length() > 80) {
            throw new BusinessException("请填写 4~80 个字符的物流单号");
        }
        if (remark != null && remark.length() > 200) {
            throw new BusinessException("发货备注不能超过 200 个字符");
        }
        if (remark != null && remark.isEmpty()) remark = null;

        Object rawItems = body == null ? null : body.get("items");
        if (!(rawItems instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException("请选择本次发货的商品及数量");
        }
        // 先校验并合并请求明细
        LinkedHashMap<Long, Integer> requestQty = new LinkedHashMap<>();
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> im)) throw new BusinessException("发货明细格式错误");
            Long itemId = parseLong(im.get("orderItemId"), "发货明细缺少订单商品 ID");
            Integer qty = parseInt(im.get("quantity"), "发货数量格式错误");
            if (qty == null || qty <= 0) throw new BusinessException("发货数量必须大于 0");
            if (requestQty.containsKey(itemId)) throw new BusinessException("同一商品请合并为一条发货明细");
            requestQty.put(itemId, qty);
        }

        List<OrderItem> allItems = fulfillmentMapper.listItemsBySub(subId);
        Map<Long, OrderItem> itemMap = new LinkedHashMap<>();
        for (OrderItem it : allItems) itemMap.put(it.getId(), it);

        LinkedHashMap<Long, LockedItem> locked = new LinkedHashMap<>();
        for (Map.Entry<Long, Integer> e : requestQty.entrySet()) {
            OrderItem item = fulfillmentMapper.lockItem(e.getKey());
            if (item == null || !item.getSubOrderId().equals(subId)) {
                throw new BusinessException("发货商品不属于该子订单");
            }
            if (!"PHYSICAL".equals(item.getProductType())) {
                throw new BusinessException("「" + item.getSpuName() + "」是虚拟商品，支付成功后已自动交付，无需物流发货");
            }
            int shipped = item.getShippedQuantity() == null ? 0 : item.getShippedQuantity();
            int refunded = item.getRefundedQuantity() == null ? 0 : item.getRefundedQuantity();
            int remaining = item.getQuantity() - shipped - refunded;
            if (e.getValue() > remaining) {
                throw new BusinessException("「" + item.getSpuName() + "」最多还可发货 " + remaining + " 件");
            }
            locked.put(item.getId(), new LockedItem(item, e.getValue()));
        }

        LocalDateTime now = LocalDateTime.now();
        OrderDelivery delivery = new OrderDelivery();
        delivery.setDeliveryNo(generateDeliveryNo());
        delivery.setOrderId(sub.getOrderId());
        delivery.setSubOrderId(subId);
        delivery.setShopId(shopId);
        delivery.setCarrier(carrier);
        delivery.setTrackingNo(trackingNo);
        delivery.setStatus("SHIPPED");
        delivery.setRemark(remark);
        delivery.setShippedBy(userId);
        delivery.setShippedAt(now);
        fulfillmentMapper.insertDelivery(delivery);

        for (LockedItem li : locked.values()) {
            OrderDeliveryItem di = new OrderDeliveryItem();
            di.setDeliveryId(delivery.getId());
            di.setOrderItemId(li.item.getId());
            di.setQuantity(li.qty);
            fulfillmentMapper.insertDeliveryItem(di);
            if (fulfillmentMapper.addShippedQuantity(li.item.getId(), li.qty) != 1) {
                throw new BusinessException(409, "「" + li.item.getSpuName() + "」可发货数量不足，请刷新后重试");
            }
        }
        addTrace(delivery.getId(), now, "商家已发货，包裹等待" + carrier + "揽收", null);

        // 检查子订单内所有实体商品是否已全部发完（退款的数量不占用发货额度）
        boolean allShipped = true;
        for (OrderItem it : allItems) {
            if (!"PHYSICAL".equals(it.getProductType())) continue;
            OrderItem fresh = fulfillmentMapper.lockItem(it.getId());
            int shipped = fresh.getShippedQuantity() == null ? 0 : fresh.getShippedQuantity();
            int refunded = fresh.getRefundedQuantity() == null ? 0 : fresh.getRefundedQuantity();
            if (shipped + refunded < fresh.getQuantity()) {
                allShipped = false;
                break;
            }
        }
        if (allShipped && "PAID".equals(status)) {
            if (fulfillmentMapper.markSubShipped(subId, now) == 1) {
                log(sub.getOrderId(), subId, "PAID", "SHIPPED", "MERCHANT", userId,
                        "订单已发货（" + carrier + " " + trackingNo + "）");
            }
        }
        recomputeMainStatus(sub.getOrderId(), "MERCHANT", userId, "子订单发货进度更新");
        // 发货后开具该子订单发票，未发货不提前开票
        invoiceService.generateForSubOrder(subId);
        return buildSubView(fulfillmentMapper.findSub(subId));
    }

    // ==================================================================
    // 买家：确认收货
    // ==================================================================

    @Transactional
    public Map<String, Object> confirmReceipt(Long userId, Long orderId, Long subOrderId) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        List<OrderSub> subs = orderSubMapper.listByOrderId(orderId);
        List<OrderSub> targets = new ArrayList<>();
        for (OrderSub sub : subs) {
            if (subOrderId != null) {
                if (sub.getId().equals(subOrderId)) {
                    if (!"SHIPPED".equals(sub.getStatus())) {
                        throw new BusinessException("该子订单当前状态为「" + orderSubStatusText(sub.getStatus()) + "」，暂不能确认收货");
                    }
                    targets.add(sub);
                }
            } else if ("SHIPPED".equals(sub.getStatus())) {
                targets.add(sub);
            }
        }
        if (targets.isEmpty()) {
            if (subOrderId != null) throw new BusinessException(404, "子订单不存在");
            throw new BusinessException("当前没有待确认收货的包裹");
        }
        LocalDateTime now = LocalDateTime.now();
        for (OrderSub sub : targets) {
            if (fulfillmentMapper.markSubCompleted(sub.getId(), now) != 1) {
                throw new BusinessException(409, "子订单状态已变更，请刷新后重试");
            }
            fulfillmentMapper.markDeliveredBySub(sub.getId(), now);
            for (OrderDelivery d : fulfillmentMapper.listDeliveriesBySub(sub.getId())) {
                addTrace(d.getId(), now, "包裹已签收，交易完成（买家确认收货）", null);
            }
            log(orderId, sub.getId(), "SHIPPED", "COMPLETED", "BUYER", userId, "买家已确认收货");
            financeService.onSubOrderCompleted(sub.getId(), "BUYER", userId);
        }
        recomputeMainStatus(orderId, "BUYER", userId, "确认收货");
        return orderService.detailById(orderId);
    }

    // ==================================================================
    // 自动确认收货
    // ==================================================================

    public int autoConfirmDue() {
        int days = configInt("order.auto_confirm_days", 7);
        LocalDateTime cutoff = LocalDateTime.now().minusDays(Math.max(days, 1));
        List<OrderSub> due = fulfillmentMapper.findAutoConfirmableSubs(cutoff);
        int count = 0;
        for (OrderSub sub : due) {
            try {
                if (autoConfirmSub(sub.getId())) count++;
            } catch (Exception ignored) {
                // 单个失败下轮重试
            }
        }
        return count;
    }

    @Transactional
    public boolean autoConfirmSub(Long subId) {
        OrderSub sub = fulfillmentMapper.lockSub(subId);
        if (sub == null || !"SHIPPED".equals(sub.getStatus())) return false;
        LocalDateTime now = LocalDateTime.now();
        if (fulfillmentMapper.markSubCompleted(subId, now) != 1) return false;
        fulfillmentMapper.markDeliveredBySub(subId, now);
        for (OrderDelivery d : fulfillmentMapper.listDeliveriesBySub(subId)) {
            addTrace(d.getId(), now, "发货后已满自动确认期限，系统自动确认收货", null);
        }
        log(sub.getOrderId(), subId, "SHIPPED", "COMPLETED", "SYSTEM", null, "发货后自动确认收货，交易完成");
        financeService.onSubOrderCompleted(subId, "SYSTEM", null);
        recomputeMainStatus(sub.getOrderId(), "SYSTEM", null, "自动确认收货");
        return true;
    }

    // ==================================================================
    // 虚拟商品交付记录（支付成功时由 PaymentService 调用）
    // ==================================================================

    @Transactional
    public void deliverVirtualItems(OrderMain order, List<OrderItem> items) {
        LocalDateTime now = LocalDateTime.now();
        for (OrderItem it : items) {
            if (!"VIRTUAL".equals(it.getProductType())) continue;
            if (fulfillmentMapper.countVirtualByItem(it.getId()) > 0) continue;
            String type = it.getVirtualDeliveryType() == null ? "CARD_KEY" : it.getVirtualDeliveryType();
            String content;
            switch (type) {
                case "CARD_KEY" -> content = "卡密已发放，请在订单详情查看并复制使用";
                case "DIGITAL_FILE" -> {
                    String key = it.getVirtualFileUrl() == null || it.getVirtualFileUrl().isBlank()
                            ? fulfillmentMapper.findVirtualFileUrl(it.getSpuId()) : it.getVirtualFileUrl();
                    if (key == null || key.isBlank()) {
                        throw new BusinessException("数字文件商品缺少文件，已停止自动交付，请联系商家补传后再发货");
                    }
                    content = "数字文件已发放，请在订单详情点击「下载数字文件」获取（下载链接 5 分钟内有效）";
                }
                case "REDEEM_CODE" -> content = "兑换码已发放，请在订单详情复制使用";
                case "MEMBERSHIP" -> {
                    Integer days = jdbcTemplate.query("SELECT membership_days FROM product_spu WHERE id = ?",
                            rs -> rs.next() ? (Integer) rs.getObject(1) : null, it.getSpuId());
                    int validDays = days == null ? 30 : Math.max(1, Math.min(days, 3650));
                    LocalDateTime expiresAt = now.plusDays(validDays);
                    jdbcTemplate.update("""
                            INSERT IGNORE INTO membership_entitlement(user_id, shop_id, spu_id, order_id, order_item_id,
                                                                      status, started_at, expires_at)
                            VALUES(?, ?, ?, ?, ?, 'ACTIVE', ?, ?)
                            """, order.getUserId(), it.getShopId(), it.getSpuId(), order.getId(), it.getId(), now, expiresAt);
                    content = "会员权益已开通，有效期至 " + expiresAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
                }
                default -> content = "虚拟商品已自动交付，请按商品说明使用或联系店铺客服";
            }
            OrderVirtualDelivery vd = new OrderVirtualDelivery();
            vd.setOrderId(order.getId());
            vd.setSubOrderId(it.getSubOrderId());
            vd.setOrderItemId(it.getId());
            vd.setShopId(it.getShopId());
            vd.setDeliveryType(type);
            vd.setDeliveryContent(content);
            vd.setStatus("DELIVERED");
            vd.setDeliveredAt(now);
            fulfillmentMapper.insertVirtualDelivery(vd);
        }
    }

    // ------------------------------------------------------------------
    // 数字文件：仅买家本人可申请短时令牌，下载接口不再暴露原始存储标识
    // ------------------------------------------------------------------

    public Map<String, Object> createDigitalFileDownload(Long userId, Long orderId, Long itemId) {
        Map<String, Object> order = jdbcTemplate.queryForMap(
                "SELECT user_id AS userId, status FROM order_main WHERE id = ?", orderId);
        if (!userId.equals(((Number) order.get("userId")).longValue())) {
            throw new BusinessException(403, "只能下载自己订单中的数字文件");
        }
        List<Map<String, Object>> items = jdbcTemplate.queryForList("""
                SELECT i.id, i.spu_id AS spuId, i.product_type AS productType,
                       i.virtual_delivery_type AS deliveryType,
                       COALESCE(NULLIF(i.virtual_file_url, ''), p.virtual_file_url) AS storageKey
                FROM order_item i LEFT JOIN product_spu p ON p.id = i.spu_id
                WHERE i.id = ? AND i.order_id = ?
                """, itemId, orderId);
        if (items.isEmpty()) throw new BusinessException(404, "订单商品不存在");
        Map<String, Object> item = items.get(0);
        if (!"VIRTUAL".equals(String.valueOf(item.get("productType")))
                || !"DIGITAL_FILE".equals(String.valueOf(item.get("deliveryType")))) {
            throw new BusinessException("该订单商品不是数字文件");
        }
        Integer delivered = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_virtual_delivery WHERE order_item_id = ? AND status = 'DELIVERED'",
                Integer.class, itemId);
        if (delivered == null || delivered == 0) {
            throw new BusinessException(409, "数字文件尚未发放，请稍后再试");
        }
        String key = item.get("storageKey") == null ? "" : String.valueOf(item.get("storageKey")).trim();
        if (key.isEmpty()) throw new BusinessException(409, "商家尚未上传数字文件，请联系商家");
        String token = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(5);
        jdbcTemplate.update("""
                INSERT INTO file_download_token(token, user_id, order_id, order_item_id, storage_key, expires_at)
                VALUES(?, ?, ?, ?, ?, ?)
                """, token, userId, orderId, itemId, key, expiresAt);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("downloadUrl", "/api/files/private/" + token);
        out.put("expiresAt", expiresAt.toString());
        out.put("expiresInSeconds", 300);
        return out;
    }

    public Map<String, Object> resolveDigitalFileToken(String token) {
        if (token == null || token.isBlank()) return null;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT storage_key AS storageKey, expires_at AS expiresAt
                FROM file_download_token WHERE token = ? AND expires_at > NOW()
                """, token);
        if (rows.isEmpty()) return null;
        jdbcTemplate.update("DELETE FROM file_download_token WHERE token = ?", token);
        return rows.get(0);
    }

    // ==================================================================
    // 订单主状态聚合
    // ==================================================================

    /**
     * 根据子订单状态聚合总订单状态：全部完成→COMPLETED；全部发货/完成/退款且至少一个已发货→SHIPPED；
     * 全部退款/取消→REFUNDED（若全退）；否则有已支付子单→PAID。状态变化时写订单状态日志。
     */
    @Transactional
    public void recomputeMainStatus(Long orderId, String operatorType, Long operatorId, String remark) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null) return;
        String old = order.getStatus();
        if ("PENDING_PAYMENT".equals(old) || "CANCELLED".equals(old)) return;
        List<OrderSub> subs = orderSubMapper.listByOrderId(orderId);
        if (subs.isEmpty()) return;
        boolean allCompletedOrRefunded = true, allShippedDone = true, hasCompleted = false, hasShipped = false;
        boolean allRefundedOrCancelled = true, hasRefunded = false;
        boolean hasPaidActive = false;
        for (OrderSub s : subs) {
            String st = s.getStatus();
            if (!"COMPLETED".equals(st) && !"REFUNDED".equals(st)) allCompletedOrRefunded = false;
            if ("COMPLETED".equals(st)) hasCompleted = true;
            if (!"SHIPPED".equals(st) && !"COMPLETED".equals(st) && !"REFUNDED".equals(st)) allShippedDone = false;
            if ("SHIPPED".equals(st)) hasShipped = true;
            if (!"REFUNDED".equals(st) && !"CANCELLED".equals(st)) allRefundedOrCancelled = false;
            if ("REFUNDED".equals(st)) hasRefunded = true;
            if ("PAID".equals(st) || "SHIPPED".equals(st) || "COMPLETED".equals(st)) hasPaidActive = true;
        }
        String next = old;
        if (allRefundedOrCancelled && hasRefunded) {
            next = "REFUNDED";
        } else if (allCompletedOrRefunded && hasCompleted) {
            next = "COMPLETED";
        } else if (allShippedDone && hasShipped) {
            next = "SHIPPED";
        } else if (hasPaidActive) {
            next = "PAID";
        }
        if (!next.equals(old)) {
            fulfillmentMapper.setMainStatus(orderId, next);
            log(orderId, null, old, next, operatorType, operatorId, remark);
        }
    }

    // ==================================================================
    // 内部
    // ==================================================================

    private Map<String, Object> buildSubView(OrderSub sub) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", sub.getId());
        m.put("orderId", sub.getOrderId());
        m.put("orderNo", sub.getOrderNo());
        m.put("subOrderNo", sub.getSubOrderNo());
        m.put("shopId", sub.getShopId());
        m.put("shopName", sub.getShopName());
        m.put("status", sub.getStatus());
        m.put("statusText", orderSubStatusText(sub.getStatus()));
        m.put("goodsAmount", sub.getGoodsAmount());
        m.put("freightAmount", sub.getFreightAmount());
        m.put("payableAmount", sub.getPayableAmount());
        m.put("refundedAmount", sub.getRefundedAmount());
        boolean receiverMasked = "PENDING_PAYMENT".equals(sub.getStatus()) || "CANCELLED".equals(sub.getStatus());
        m.put("receiver", receiverOf(sub, receiverMasked));
        m.put("receiverMasked", receiverMasked);
        m.put("buyerRemark", sub.getBuyerRemark());
        m.put("shippedAt", sub.getShippedAt());
        m.put("completedAt", sub.getCompletedAt());
        m.put("createdAt", sub.getCreatedAt());

        List<OrderItem> items = fulfillmentMapper.listItemsBySub(sub.getId());
        Map<Long, Map<String, Object>> virtualByItem = new LinkedHashMap<>();
        for (OrderVirtualDelivery vd : fulfillmentMapper.listVirtualByOrder(sub.getOrderId())) {
            if (!vd.getSubOrderId().equals(sub.getId())) continue;
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("id", vd.getId());
            vm.put("deliveryType", vd.getDeliveryType());
            vm.put("deliveryContent", vd.getDeliveryContent());
            vm.put("status", vd.getStatus());
            vm.put("deliveredAt", vd.getDeliveredAt());
            virtualByItem.put(vd.getOrderItemId(), vm);
        }
        Map<Long, List<Map<String, Object>>> deliveryItemsByItem = new LinkedHashMap<>();
        List<OrderDelivery> deliveries = fulfillmentMapper.listDeliveriesBySub(sub.getId());
        List<Map<String, Object>> deliveryViews = new ArrayList<>();
        for (OrderDelivery d : deliveries) {
            Map<String, Object> dm = deliveryView(d);
            for (Map<String, Object> di : (List<Map<String, Object>>) dm.get("items")) {
                Long itemId = (Long) di.get("orderItemId");
                deliveryItemsByItem.computeIfAbsent(itemId, k -> new ArrayList<>()).add(dm);
            }
            deliveryViews.add(dm);
        }
        List<Map<String, Object>> itemViews = new ArrayList<>();
        for (OrderItem it : items) {
            Map<String, Object> iv = new LinkedHashMap<>();
            iv.put("id", it.getId());
            iv.put("orderId", it.getOrderId());
            iv.put("subOrderId", it.getSubOrderId());
            iv.put("spuId", it.getSpuId());
            iv.put("skuId", it.getSkuId());
            iv.put("spuName", it.getSpuName());
            iv.put("skuCode", it.getSkuCode());
            iv.put("spec", parseSpec(it.getSpecJson()));
            iv.put("imageUrl", it.getImageUrl());
            iv.put("productType", it.getProductType());
            iv.put("virtualDeliveryType", it.getVirtualDeliveryType());
            iv.put("unitPrice", it.getUnitPrice());
            iv.put("quantity", it.getQuantity());
            iv.put("totalAmount", it.getTotalAmount());
            int shipped = it.getShippedQuantity() == null ? 0 : it.getShippedQuantity();
            int refunded = it.getRefundedQuantity() == null ? 0 : it.getRefundedQuantity();
            iv.put("shippedQuantity", shipped);
            iv.put("refundedQuantity", refunded);
            iv.put("refundedAmount", it.getRefundedAmount());
            iv.put("remainingShippable", Math.max(0, it.getQuantity() - shipped - refunded));
            iv.put("virtualDelivery", virtualByItem.get(it.getId()));
            itemViews.add(iv);
        }
        m.put("items", itemViews);
        m.put("deliveries", deliveryViews);
        m.put("canShip", ("PAID".equals(sub.getStatus()) || "SHIPPED".equals(sub.getStatus()))
                && items.stream().anyMatch(it -> "PHYSICAL".equals(it.getProductType())
                && (it.getQuantity() - nz(it.getShippedQuantity()) - nz(it.getRefundedQuantity())) > 0));
        return m;
    }

    private Map<String, Object> receiverOf(OrderSub s, boolean masked) {
        Map<String, Object> r = new LinkedHashMap<>();
        String region = s.getReceiverRegion() == null ? "" : s.getReceiverRegion().trim();
        String addr = s.getReceiverAddress() == null ? "" : s.getReceiverAddress().trim();
        r.put("name", masked ? PrivacyMask.name(s.getReceiverName()) : s.getReceiverName());
        r.put("phone", masked ? PrivacyMask.phone(s.getReceiverPhone()) : s.getReceiverPhone());
        r.put("region", region);
        r.put("address", masked ? PrivacyMask.address(addr) : addr);
        r.put("fullAddress", masked ? (region.isEmpty() ? "详细地址待支付后可见" : region + " · 详细地址待支付后可见")
                : (addr.startsWith(region) ? addr : (addr.isEmpty() ? region : region + " " + addr)));
        r.put("masked", masked);
        return r;
    }

    /** 供 OrderService 复用的包裹视图构建 */
    public Map<String, Object> deliveryView(OrderDelivery d) {
        Map<String, Object> dm = new LinkedHashMap<>();
        dm.put("id", d.getId());
        dm.put("deliveryNo", d.getDeliveryNo());
        dm.put("orderId", d.getOrderId());
        dm.put("subOrderId", d.getSubOrderId());
        dm.put("carrier", d.getCarrier());
        dm.put("trackingNo", d.getTrackingNo());
        dm.put("status", d.getStatus());
        dm.put("statusText", "DELIVERED".equals(d.getStatus()) ? "已签收" : "运输中");
        dm.put("remark", d.getRemark());
        dm.put("shippedAt", d.getShippedAt());
        dm.put("deliveredAt", d.getDeliveredAt());
        Map<Long, OrderItem> itemMap = new LinkedHashMap<>();
        for (OrderItem it : fulfillmentMapper.listItemsByOrder(d.getOrderId())) itemMap.put(it.getId(), it);
        List<Map<String, Object>> items = new ArrayList<>();
        for (OrderDeliveryItem di : fulfillmentMapper.listDeliveryItems(d.getId())) {
            OrderItem it = itemMap.get(di.getOrderItemId());
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("orderItemId", di.getOrderItemId());
            im.put("quantity", di.getQuantity());
            im.put("spuName", it == null ? "" : it.getSpuName());
            im.put("imageUrl", it == null ? null : it.getImageUrl());
            im.put("spec", it == null ? Map.of() : parseSpec(it.getSpecJson()));
            items.add(im);
        }
        dm.put("items", items);
        List<Map<String, Object>> traces = new ArrayList<>();
        for (OrderLogisticsTrace t : fulfillmentMapper.listTraces(d.getId())) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("id", t.getId());
            tm.put("traceTime", t.getTraceTime());
            tm.put("description", t.getDescription());
            tm.put("location", t.getLocation());
            traces.add(tm);
        }
        dm.put("traces", traces);
        return dm;
    }

    private void addTrace(Long deliveryId, LocalDateTime time, String description, String location) {
        OrderLogisticsTrace t = new OrderLogisticsTrace();
        t.setDeliveryId(deliveryId);
        t.setTraceTime(time);
        t.setDescription(description);
        t.setLocation(location);
        fulfillmentMapper.insertTrace(t);
    }

    private void log(Long orderId, Long subId, String from, String to, String opType, Long opId, String remark) {
        OrderStatusLog l = new OrderStatusLog();
        l.setOrderId(orderId);
        l.setSubOrderId(subId);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorType(opType);
        l.setOperatorId(opId);
        l.setRemark(remark != null && remark.length() > 255 ? remark.substring(0, 255) : remark);
        statusLogMapper.insert(l);
    }

    public String generateDeliveryNo() {
        return "DL" + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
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

    private Map<String, Object> parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String normalizeFilter(String status) {
        if (status == null) return null;
        String st = status.trim().toUpperCase();
        return st.isEmpty() || "ALL".equals(st) ? null : st;
    }

    private String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return body.get(key).toString().trim();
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

    private int nz(Integer v) {
        return v == null ? 0 : v;
    }

    public static String orderSubStatusText(String status) {
        if (status == null) return "";
        return switch (status) {
            case "PENDING_PAYMENT" -> "待支付";
            case "PAID" -> "待发货";
            case "SHIPPED" -> "已发货";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            case "REFUNDED" -> "已退款";
            default -> status;
        };
    }

    private static class LockedItem {
        final OrderItem item;
        final int qty;

        LockedItem(OrderItem item, int qty) {
            this.item = item;
            this.qty = qty;
        }
    }
}