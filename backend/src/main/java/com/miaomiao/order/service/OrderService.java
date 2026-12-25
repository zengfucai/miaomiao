package com.miaomiao.order.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.address.entity.UserAddress;
import com.miaomiao.address.service.AddressService;
import com.miaomiao.aftersale.entity.AfterSale;
import com.miaomiao.aftersale.entity.RefundRecord;
import com.miaomiao.aftersale.mapper.AftersaleMapper;
import com.miaomiao.aftersale.service.AftersaleService;
import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.WebUtils;
import com.miaomiao.user.mapper.RoleMapper;
import com.miaomiao.fulfillment.entity.*;
import com.miaomiao.fulfillment.mapper.FulfillmentMapper;
import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.cart.entity.CartItem;
import com.miaomiao.cart.mapper.CartMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.finance.service.FinanceService;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.order.entity.*;
import com.miaomiao.order.mapper.*;
import com.miaomiao.payment.entity.PaymentRecord;
import com.miaomiao.payment.mapper.PaymentRecordMapper;
import com.miaomiao.shipping.service.FreightService;
import com.miaomiao.wallet.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 订单服务：结算预览、多店铺拆单创建、订单快照、库存预占、查询、取消、超时关闭。
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_QUANTITY = 999;

    private final CartMapper cartMapper;
    private final AddressService addressService;
    private final FreightService freightService;
    private final InventoryService inventoryService;
    private final CardKeyService cardKeyService;
    private final OrderMainMapper orderMainMapper;
    private final OrderSubMapper orderSubMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderStatusLogMapper statusLogMapper;
    private final OrderCardMapper orderCardMapper;
    private final PaymentRecordMapper paymentMapper;
    private final FulfillmentMapper fulfillmentMapper;
    private final AftersaleMapper aftersaleMapper;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final com.miaomiao.operation.service.OperationService operationService;
    private final WalletService walletService;
    private final RoleMapper roleMapper;
    private final AuditService auditService;
    private final FinanceService financeService;

    // ==================================================================
    // 结算预览
    // ==================================================================

    public Map<String, Object> preview(Long userId, Map<String, Object> body) {
        String regionCode = null;
        Long addressId = parseLong(body == null ? null : body.get("addressId"));
        if (addressId != null) {
            UserAddress address = addressService.requireOwned(userId, addressId);
            regionCode = address.getProvinceCode();
        } else if (body != null && body.get("regionCode") != null) {
            regionCode = body.get("regionCode").toString().trim().toUpperCase();
            if (regionCode.isEmpty()) regionCode = null;
        }
        List<CartItem> items = resolveCheckoutItems(userId, parseIds(body == null ? null : body.get("itemIds")));
        List<ShopGroup> groups = groupAndCalculate(items, regionCode);
        String rawDelivery = body == null || body.get("deliveryMethod") == null
                ? "EXPRESS" : body.get("deliveryMethod").toString().trim().toUpperCase();
        // 加急/自提尚未完成全链路（自提核销、加急履约），先下线，仅保留普通快递
        String deliveryMethod = "EXPRESS";
        if ("PICKUP".equals(deliveryMethod)) {
            for (ShopGroup g : groups) g.freightAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal totalGoods = BigDecimal.ZERO;
        BigDecimal totalFreight = BigDecimal.ZERO;
        Map<Long, BigDecimal> goodsByShop = new LinkedHashMap<>();
        for (ShopGroup g : groups) {
            totalGoods = totalGoods.add(g.goodsAmount);
            totalFreight = totalFreight.add(g.freightAmount);
            goodsByShop.put(g.shopId, g.goodsAmount);
        }
        totalGoods = totalGoods.setScale(2, RoundingMode.HALF_UP);
        totalFreight = totalFreight.setScale(2, RoundingMode.HALF_UP);
        Long userCouponId = parseLong(body == null ? null : body.get("userCouponId"));
        Map<String, Object> coupon = operationService.prepareCoupon(userId, userCouponId, totalGoods, totalFreight, goodsByShop);
        Map<Long, BigDecimal> shopDiscounts = normalizeShopDiscounts(groups, coupon);
        BigDecimal couponDiscount = sumDiscounts(shopDiscounts);
        if (coupon != null) {
            coupon.put("discount", couponDiscount);
            coupon.put("shopDiscounts", shopDiscounts);
        }
        return buildPreviewView(groups, regionCode, addressId, coupon, shopDiscounts, couponDiscount);
    }

    // ==================================================================
    // 创建订单（多店铺拆单 + 快照 + 库存预占）
    // ==================================================================

    @Transactional
    public Map<String, Object> create(Long userId, Map<String, Object> body) {
        Integer recentOrders = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_main WHERE user_id = ? AND created_at >= DATE_SUB(NOW(), INTERVAL 60 SECOND)",
                Integer.class, userId);
        if (recentOrders != null && recentOrders >= 20) {
            throw new BusinessException("下单过于频繁，请稍后再试");
        }
        Long addressId = parseLong(body == null ? null : body.get("addressId"));
        String buyerRemark = body.get("buyerRemark") == null ? null : body.get("buyerRemark").toString().trim();
        if (buyerRemark != null && buyerRemark.isEmpty()) buyerRemark = null;
        if (buyerRemark != null && buyerRemark.length() > 255) {
            throw new BusinessException("买家留言不能超过 255 个字符");
        }
        List<Long> itemIds = parseIds(body.get("itemIds"));
        List<CartItem> items = resolveCheckoutItems(userId, itemIds);
        for (CartItem ci : items) {
            if ("VIRTUAL".equals(ci.getProductType()) && ci.getQuantity() != null && ci.getQuantity() > 1) {
                String type = ci.getVirtualDeliveryType();
                if (!"CARD_KEY".equals(type) && !"REDEEM_CODE".equals(type)) {
                    throw new BusinessException("会员权益/数字文件商品单次限购 1 件，请修改数量后重新提交");
                }
            }
        }
        boolean virtualOnly = !items.isEmpty()
                && items.stream().allMatch(ci -> "VIRTUAL".equals(ci.getProductType()));
        UserAddress address = null;
        if (addressId != null) {
            address = addressService.requireOwned(userId, addressId);
        } else if (!virtualOnly) {
            throw new BusinessException("请选择收货地址");
        }
        String rawDelivery = body.get("deliveryMethod") == null ? "EXPRESS" : body.get("deliveryMethod").toString().trim().toUpperCase();
        // 加急/自提尚未完成全链路（自提核销、加急履约），先下线，仅保留普通快递
        String deliveryMethod = "EXPRESS";
        List<ShopGroup> groups = groupAndCalculate(items, address == null ? null : address.getProvinceCode());
        if ("PICKUP".equals(deliveryMethod) || virtualOnly) {
            // 上门自提、纯虚拟商品不产生运费
            for (ShopGroup g : groups) g.freightAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        LocalDateTime now = LocalDateTime.now();
        int timeoutMinutes = configInt("order.pay_timeout_minutes", 30);
        LocalDateTime payTimeoutAt = now.plusMinutes(timeoutMinutes);
        int reserveGraceMinutes = 5;

        BigDecimal totalGoods = BigDecimal.ZERO;
        BigDecimal totalFreight = BigDecimal.ZERO;
        for (ShopGroup g : groups) {
            totalGoods = totalGoods.add(g.goodsAmount);
            totalFreight = totalFreight.add(g.freightAmount);
        }
        totalGoods = totalGoods.setScale(2, RoundingMode.HALF_UP);
        totalFreight = totalFreight.setScale(2, RoundingMode.HALF_UP);
        BigDecimal payable = totalGoods.add(totalFreight).setScale(2, RoundingMode.HALF_UP);
        Map<Long, BigDecimal> goodsByShop = new LinkedHashMap<>();
        for (ShopGroup g : groups) goodsByShop.put(g.shopId, g.goodsAmount);
        Long userCouponId = parseLong(body.get("userCouponId"));
        Map<String, Object> coupon = operationService.prepareCoupon(userId, userCouponId, totalGoods, totalFreight, goodsByShop);
        Map<Long, BigDecimal> shopDiscounts = normalizeShopDiscounts(groups, coupon);
        BigDecimal couponDiscount = sumDiscounts(shopDiscounts);
        if (coupon != null) {
            coupon.put("discount", couponDiscount);
            coupon.put("shopDiscounts", shopDiscounts);
        }
        payable = payable.subtract(couponDiscount).setScale(2, RoundingMode.HALF_UP);
        if (payable.compareTo(new BigDecimal("0.01")) < 0) payable = new BigDecimal("0.01");

        String region = address == null ? "虚拟商品" : joinRegion(address.getProvince(), address.getCity(), address.getDistrict());
        String fullAddress = address == null ? "无需收货地址" : region + " " + address.getDetail();

        OrderMain order = new OrderMain();
        order.setOrderNo(generateOrderNo());
        order.setUserId(userId);
        order.setStatus("PENDING_PAYMENT");
        order.setGoodsAmount(totalGoods);
        order.setFreightAmount(totalFreight);
        order.setPayableAmount(payable);
        order.setPaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        order.setReceiverName(address == null ? "虚拟商品" : address.getReceiverName());
        order.setReceiverPhone(address == null ? "-" : address.getPhone());
        order.setReceiverProvinceCode(address == null ? "OTHER" : address.getProvinceCode());
        order.setReceiverRegion(region);
        order.setReceiverAddress(fullAddress);
        order.setBuyerRemark(buyerRemark);
        order.setDeliveryMethod(deliveryMethod);
        String invoiceTitle = body.get("invoiceTitle") == null ? null : body.get("invoiceTitle").toString().trim();
        String invoiceTaxNo = body.get("invoiceTaxNo") == null ? null : body.get("invoiceTaxNo").toString().trim();
        String invoiceEmail = body.get("invoiceEmail") == null ? null : body.get("invoiceEmail").toString().trim();
        if (invoiceTitle != null && invoiceTitle.length() > 150) throw new BusinessException("发票抬头不能超过 150 字");
        if (invoiceTaxNo != null && invoiceTaxNo.length() > 50) throw new BusinessException("税号不能超过 50 字");
        if (invoiceEmail != null && !invoiceEmail.isEmpty() && !invoiceEmail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BusinessException("发票接收邮箱格式不正确");
        }
        order.setInvoiceTitle(invoiceTitle == null || invoiceTitle.isEmpty() ? null : invoiceTitle);
        order.setInvoiceTaxNo(invoiceTaxNo == null || invoiceTaxNo.isEmpty() ? null : invoiceTaxNo);
        order.setInvoiceEmail(invoiceEmail == null || invoiceEmail.isEmpty() ? null : invoiceEmail);
        order.setPayTimeoutAt(payTimeoutAt);
        orderMainMapper.insert(order);
        if (order.getInvoiceTitle() != null) {
            jdbcTemplate.update("UPDATE order_main SET invoice_applied_at = ? WHERE id = ?", now, order.getId());
        }

        int seq = 1;
        List<Long> usedCartItemIds = new ArrayList<>();
        for (ShopGroup g : groups) {
            OrderSub sub = new OrderSub();
            sub.setOrderId(order.getId());
            sub.setOrderNo(order.getOrderNo());
            sub.setSubOrderNo(order.getOrderNo() + "-" + String.format("%02d", seq++));
            sub.setShopId(g.shopId);
            sub.setShopName(g.shopName);
            sub.setUserId(userId);
            sub.setStatus("PENDING_PAYMENT");
            sub.setGoodsAmount(g.goodsAmount);
            sub.setFreightAmount(g.freightAmount);
            BigDecimal subDiscount = shopDiscounts.getOrDefault(g.shopId, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal subPayable = g.goodsAmount.add(g.freightAmount).subtract(subDiscount).setScale(2, RoundingMode.HALF_UP);
            if (subPayable.compareTo(new BigDecimal("0.01")) < 0) subPayable = new BigDecimal("0.01");
            sub.setPayableAmount(subPayable);
            sub.setCouponAmount(subDiscount.setScale(2, RoundingMode.HALF_UP));
            sub.setReceiverName(address == null ? "虚拟商品" : address.getReceiverName());
            sub.setReceiverPhone(address == null ? "-" : address.getPhone());
            sub.setReceiverRegion(region);
            sub.setReceiverAddress(fullAddress);
            sub.setBuyerRemark(buyerRemark);
            orderSubMapper.insert(sub);

            Map<Long, BigDecimal> itemCoupons = allocateItemCoupons(g, subDiscount);
            for (CartItem ci : g.items) {
                BigDecimal unitPrice = ci.getPrice().setScale(2, RoundingMode.HALF_UP);
                BigDecimal totalAmount = unitPrice.multiply(BigDecimal.valueOf(ci.getQuantity()))
                        .setScale(2, RoundingMode.HALF_UP);
                OrderItem oi = new OrderItem();
                oi.setOrderId(order.getId());
                oi.setSubOrderId(sub.getId());
                oi.setShopId(g.shopId);
                oi.setSpuId(ci.getSpuId());
                oi.setSkuId(ci.getSkuId());
                oi.setSpuName(ci.getSpuName());
                oi.setSkuCode(ci.getSkuCode());
                oi.setSpecJson(ci.getSpecJson());
                oi.setImageUrl(ci.getSkuImage() != null && !ci.getSkuImage().isBlank()
                        ? ci.getSkuImage() : ci.getMainImage());
                oi.setProductType(ci.getProductType());
                oi.setVirtualDeliveryType(ci.getVirtualDeliveryType() == null ? "NONE" : ci.getVirtualDeliveryType());
                if ("VIRTUAL".equals(ci.getProductType()) && "DIGITAL_FILE".equals(ci.getVirtualDeliveryType())) {
                    oi.setVirtualFileUrl(jdbcTemplate.query(
                            "SELECT virtual_file_url FROM product_spu WHERE id = ?",
                            rs -> rs.next() ? rs.getString(1) : null, ci.getSpuId()));
                }
                oi.setUnitPrice(unitPrice);
                oi.setQuantity(ci.getQuantity());
                oi.setTotalAmount(totalAmount);
                oi.setCouponAmount(itemCoupons.getOrDefault(ci.getId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
                orderItemMapper.insert(oi);

                // 以订单明细为预占单据，同 SKU 也彼此隔离；过期时间比支付截止多 5 分钟宽限，由订单超时任务先取消订单释放
                inventoryService.reserve(ci.getSkuId(), ci.getQuantity(), "ORDER_ITEM", oi.getId(),
                        payTimeoutAt.plusMinutes(reserveGraceMinutes));
                usedCartItemIds.add(ci.getId());
            }
        }
        // 下单成功后从购物车移除本次结算商品
        cartMapper.deleteByIds(userId, usedCartItemIds);
        log(order.getId(), null, null, "PENDING_PAYMENT", "BUYER", userId, "提交订单，共 " + groups.size() + " 个店铺");
        operationService.recordCouponUsed(coupon, order);
        operationService.notify(userId, "ORDER", "订单提交成功", "订单 " + order.getOrderNo() + " 已提交，请尽快完成支付", "ORDER", order.getId());
        return detailById(order.getId());
    }

    // ==================================================================
    // 买家订单查询
    // ==================================================================

    public PageResult<Map<String, Object>> listMyOrders(Long userId, String status, String keyword, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String st = status == null ? null : status.trim().toUpperCase();
        if (st != null && st.isEmpty()) st = null;
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && kw.isEmpty()) kw = null;
        long total = orderMainMapper.countByUser(userId, st, kw);
        List<OrderMain> rows = orderMainMapper.listByUser(userId, st, kw, (p - 1) * s, s);
        List<Map<String, Object>> list = new ArrayList<>();
        for (OrderMain o : rows) {
            list.add(buildSummary(o));
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> getDetail(Long userId, Long orderId) {
        OrderMain order = orderMainMapper.findById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        Map<String, Object> detail = buildDetail(order);
        // 支付前后都返回订单优惠券，避免只有支付后才出现优惠行
        detail.put("coupon", operationService.orderCoupon(orderId));
        return detail;
    }

    public Map<String, Object> detailById(Long orderId) {
        OrderMain order = orderMainMapper.findById(orderId);
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        Map<String, Object> detail = buildDetail(order);
        detail.put("coupon", operationService.orderCoupon(orderId));
        return detail;
    }

    // ==================================================================
    // 取消 / 超时关闭
    // ==================================================================

    @Transactional
    public Map<String, Object> cancelMyOrder(Long userId, Long orderId, String reason) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        if ("PENDING_PAYMENT".equals(order.getStatus())) {
            // 待支付订单直接取消
        } else if ("PAID".equals(order.getStatus())) {
            // 已支付但尚未发货：允许取消并原路退回喵币；已交付的虚拟商品不允许取消
            Long virtualCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM order_item WHERE order_id = ? AND product_type = 'VIRTUAL'
                    """, Long.class, orderId);
            Long shippedCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM order_sub WHERE order_id = ? AND status <> 'PAID'
                    """, Long.class, orderId);
            if (virtualCount != null && virtualCount > 0) {
                throw new BusinessException("订单含已交付的虚拟商品，不能直接取消；请申请售后处理");
            }
            if (shippedCount != null && shippedCount > 0) {
                throw new BusinessException("订单已发货，不能取消；请在收到商品后申请退货退款");
            }
        } else {
            throw new BusinessException("当前订单状态不可取消");
        }
        String r = reason == null || reason.isBlank() ? "买家取消订单" : reason.trim();
        if (r.length() > 200) r = r.substring(0, 200);
        doCancel(order, "BUYER", userId, r);
        return detailById(orderId);
    }

    /** 发货前修改收货地址：仅待发货订单可改，已发货/含虚拟商品不可改 */
    @Transactional
    public Map<String, Object> updateReceiverAddress(Long userId, Long orderId, Map<String, Object> body) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !order.getUserId().equals(userId)) throw new BusinessException(404, "订单不存在");
        if (!"PAID".equals(order.getStatus())) throw new BusinessException("只有待发货订单可以修改地址");
        Long shipped = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_sub WHERE order_id = ? AND status <> 'PAID'", Long.class, orderId);
        if (shipped != null && shipped > 0) throw new BusinessException("订单已发货，不能再修改地址");
        Long virtualCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_item WHERE order_id = ? AND product_type = 'VIRTUAL'", Long.class, orderId);
        if (virtualCount != null && virtualCount > 0) throw new BusinessException("虚拟商品订单无需收货地址");
        String name = str(body, "receiverName");
        String phone = str(body, "receiverPhone");
        String provinceCode = str(body, "provinceCode");
        String region = str(body, "region");
        String address = str(body, "address");
        if (name == null || name.length() < 2 || name.length() > 40) throw new BusinessException("请填写 2~40 个字符的收货人姓名");
        if (phone == null || !phone.matches("^1[3-9]\\d{9}$")) throw new BusinessException("请填写正确的 11 位手机号");
        if (region == null || region.isBlank()) throw new BusinessException("请选择收货地区");
        if (address == null || address.trim().length() < 5) throw new BusinessException("请填写详细收货地址");
        jdbcTemplate.update("""
                UPDATE order_main SET receiver_name = ?, receiver_phone = ?, receiver_province_code = ?,
                       receiver_region = ?, receiver_address = ?, updated_at = NOW()
                WHERE id = ? AND status = 'PAID'
                """, name.trim(), phone.trim(), provinceCode == null ? "" : provinceCode.trim(),
                region.trim(), address.trim(), orderId);
        // 商家订单、发货弹窗、面单读的是子订单收货快照，必须同步，否则改完地址商家仍看到旧地址
        jdbcTemplate.update("""
                UPDATE order_sub SET receiver_name = ?, receiver_phone = ?, receiver_region = ?, receiver_address = ?
                WHERE order_id = ? AND status = 'PAID'
                """, name.trim(), phone.trim(), region.trim(), address.trim(), orderId);
        auditService.record("ORDER_ADDRESS_UPDATE", "ORDER", orderId,
                "orderNo=" + order.getOrderNo() + ", newAddress=" + region + " " + address,
                com.miaomiao.common.WebUtils.currentIp());
        operationService.notify(userId, "ORDER", "收货地址已修改",
                "订单 " + order.getOrderNo() + " 的收货地址已更新，商家将按新地址发货。", "ORDER", orderId);
        return detailById(orderId);
    }

    private String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String v = String.valueOf(body.get(key)).trim();
        return v.isEmpty() ? null : v;
    }

    /** 买家催发货：只对待发货子订单生效，同一子订单 10 分钟内只允许催一次 */
    @Transactional
    public Map<String, Object> urgeShipment(Long userId, Long orderId, Long subOrderId) {
        OrderMain order = orderMainMapper.findById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BusinessException(404, "订单不存在");
        }
        StringBuilder subSql = new StringBuilder("SELECT id, shop_id FROM order_sub WHERE order_id = ? AND status = 'PAID'");
        List<Object> subArgs = new ArrayList<>();
        subArgs.add(orderId);
        if (subOrderId != null) {
            subSql.append(" AND id = ?");
            subArgs.add(subOrderId);
        }
        subSql.append(" ORDER BY id");
        List<Map<String, Object>> subs = jdbcTemplate.queryForList(subSql.toString(), subArgs.toArray());
        if (subs.isEmpty()) {
            throw new BusinessException("当前商品不是待发货状态，暂不能催发货");
        }
        LocalDateTime now = LocalDateTime.now();
        Set<Long> receiverIds = new LinkedHashSet<>();
        int sent = 0;
        for (Map<String, Object> sub : subs) {
            Long subId = ((Number) sub.get("id")).longValue();
            Long shopId = ((Number) sub.get("shop_id")).longValue();
            List<Map<String, Object>> lastRows = jdbcTemplate.queryForList(
                    "SELECT created_at FROM order_status_log WHERE sub_order_id = ? AND operator_type = 'BUYER' AND remark LIKE '催发货%' ORDER BY id DESC LIMIT 1",
                    subId);
            if (!lastRows.isEmpty()) {
                Object raw = lastRows.get(0).get("created_at");
                LocalDateTime last = raw instanceof java.sql.Timestamp ts
                        ? ts.toLocalDateTime() : (LocalDateTime) raw;
                if (last.plusMinutes(10).isAfter(now)) {
                    continue;
                }
            }
            log(order.getId(), subId, "PAID", "PAID", "BUYER", userId, "催发货：买家提醒商家尽快发货");
            sent++;
            List<Map<String, Object>> owner = jdbcTemplate.queryForList(
                    "SELECT m.user_id FROM shop s JOIN merchant m ON m.id = s.merchant_id WHERE s.id = ?", shopId);
            if (!owner.isEmpty() && owner.get(0).get("user_id") != null) {
                receiverIds.add(((Number) owner.get(0).get("user_id")).longValue());
            }
            receiverIds.addAll(jdbcTemplate.queryForList(
                    "SELECT DISTINCT user_id FROM shop_staff WHERE shop_id = ? AND status = 'ACTIVE' AND (role_id = 6 OR FIND_IN_SET('6', extra_role_ids))",
                    Long.class, shopId));
        }
        if (sent == 0) {
            throw new BusinessException(429, "刚刚已经催过发货了，请 10 分钟后再试");
        }
        for (Long receiverId : receiverIds) {
            operationService.notify(receiverId, "ORDER", "买家催发货",
                    "订单 " + order.getOrderNo() + " 买家提醒尽快发货，请及时处理", "ORDER", orderId);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("shopCount", sent);
        result.put("nextAllowedAt", now.plusMinutes(10));
        result.put("message", sent < subs.size() ? "已提醒商家尽快发货，部分商品刚刚已催过" : "已提醒商家尽快发货");
        return result;
    }

    /** 系统超时关闭（由 OrderExpireJob 逐单调用，独立事务） */
    @Transactional
    public boolean cancelExpiredOrder(Long orderId) {
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null || !"PENDING_PAYMENT".equals(order.getStatus())) {
            return false;
        }
        if (order.getPayTimeoutAt() != null && order.getPayTimeoutAt().isAfter(LocalDateTime.now())) {
            return false;
        }
        doCancel(order, "SYSTEM", null, "超时未支付，系统自动取消");
        return true;
    }

    private void doCancel(OrderMain order, String operatorType, Long operatorId, String reason) {
        String from = order.getStatus();
        List<OrderItem> items = orderItemMapper.listByOrderId(order.getId());
        for (OrderItem item : items) {
            inventoryService.releaseByRef("ORDER_ITEM", item.getId());
        }
        paymentMapper.cancelPendingByOrder(order.getId());
        // 喵币支付的订单取消时，已支付喵币原路退回钱包（同一订单只退一次，不退现金）
        if (order.getPaidAmount() != null && order.getPaidAmount().compareTo(BigDecimal.ZERO) > 0) {
            walletService.refundForOrder(order.getId(), order.getUserId(), order.getPaidAmount(),
                    "CANCEL-" + order.getOrderNo(), "订单取消退款入账：" + order.getOrderNo());
        }
        orderMainMapper.markCancelled(order.getId(), from, LocalDateTime.now(), reason);
        orderSubMapper.forceStatusByOrder(order.getId(), "CANCELLED");
        financeService.onOrderCancelled(order.getId());
        log(order.getId(), null, from, "CANCELLED", operatorType, operatorId, reason);
        boolean couponReleased = operationService.releaseCouponForOrder(order.getId());
        operationService.notify(order.getUserId(), "ORDER", "订单已取消",
                "订单 " + order.getOrderNo() + " 已取消：" + reason
                        + (couponReleased ? "；使用的优惠券已退回账户" : "；本单未使用优惠券"), "ORDER", order.getId());
    }

    /** 后台修改订单状态：仅允许安全的状态修正，资金类操作（退款）走强制退款接口 */
    @Transactional
    public Map<String, Object> adminUpdateStatus(Long adminId, Long orderId, String targetStatus, String reason) {
        String target = targetStatus == null ? "" : targetStatus.trim().toUpperCase();
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的状态变更原因");
        }
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null) throw new BusinessException(404, "订单不存在");
        String from = order.getStatus();
        if (target.equals(from)) throw new BusinessException("订单已经是当前状态");
        switch (target) {
            case "CANCELLED" -> {
                if (!"PENDING_PAYMENT".equals(from)) {
                    throw new BusinessException("只有待支付订单可以直接取消；已支付订单请使用强制退款");
                }
                doCancel(order, "ADMIN", adminId, "管理员取消：" + r);
            }
            case "SHIPPED" -> {
                if (!"PAID".equals(from)) throw new BusinessException("只有已支付待发货订单可以改为已发货");
                fulfillmentMapper.setMainStatus(orderId, "SHIPPED");
                orderSubMapper.updateStatusByOrder(orderId, "PAID", "SHIPPED");
                log(orderId, null, from, "SHIPPED", "ADMIN", adminId, r);
                operationService.notify(order.getUserId(), "ORDER", "订单状态已更新",
                        "订单 " + order.getOrderNo() + " 已由平台更新为已发货：" + r, "ORDER", orderId);
            }
            case "COMPLETED" -> {
                if (!"PAID".equals(from) && !"SHIPPED".equals(from)) {
                    throw new BusinessException("只有已支付/已发货订单可以改为已完成");
                }
                List<Long> completedSubs = jdbcTemplate.queryForList(
                        "SELECT id FROM order_sub WHERE order_id = ? AND status IN ('PAID','SHIPPED')", Long.class, orderId);
                fulfillmentMapper.setMainStatus(orderId, "COMPLETED");
                jdbcTemplate.update("UPDATE order_sub SET status = 'COMPLETED' WHERE order_id = ? AND status IN ('PAID','SHIPPED')", orderId);
                for (Long subId : completedSubs) {
                    financeService.onSubOrderCompleted(subId, "ADMIN", adminId);
                }
                log(orderId, null, from, "COMPLETED", "ADMIN", adminId, r);
                operationService.notify(order.getUserId(), "ORDER", "订单状态已更新",
                        "订单 " + order.getOrderNo() + " 已由平台更新为已完成：" + r, "ORDER", orderId);
            }
            default -> throw new BusinessException("不支持修改为该状态；可改为 CANCELLED / SHIPPED / COMPLETED，退款请使用强制退款");
        }
        auditService.record("ORDER_STATUS_UPDATE", "ORDER", orderId,
                "orderNo=" + order.getOrderNo() + ", from=" + from + ", to=" + target + ", reason=" + r,
                WebUtils.currentIp(), from, target);
        return detailById(orderId);
    }

    /** 后台强制退款：仅超级管理员可调用，退回剩余实付金额（含运费），写钱包流水/订单日志/审计日志 */
    @Transactional
    public Map<String, Object> adminForceRefund(Long adminId, Long orderId, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的强制退款原因");
        }
        OrderMain order = orderMainMapper.findByIdForUpdate(orderId);
        if (order == null) throw new BusinessException(404, "订单不存在");
        String from = order.getStatus();
        if ("PENDING_PAYMENT".equals(from) || "CANCELLED".equals(from) || "CLOSED".equals(from)) {
            throw new BusinessException("该订单未支付或已取消，无需退款");
        }
        BigDecimal paid = order.getPaidAmount() == null ? BigDecimal.ZERO : order.getPaidAmount();
        BigDecimal refunded = order.getRefundedAmount() == null ? BigDecimal.ZERO : order.getRefundedAmount();
        BigDecimal remaining = paid.subtract(refunded);
        if (paid.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("该订单没有已支付金额");
        }
        if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("该订单已全额退款，无需重复退款");
        }
        if (!"WALLET".equals(order.getPaymentMethod())) {
            throw new BusinessException("后台强制退款目前仅支持喵币支付订单，其他支付方式请走原支付渠道");
        }
        if (fulfillmentMapper.addMainRefundedAmount(orderId, remaining) != 1) {
            throw new BusinessException(409, "退款金额超出订单实付，请刷新后重试");
        }
        // 先快照订单项，再批量把 refunded_amount 置满；否则财务联动按“已退金额”计算会得到 0
        List<OrderItem> refundItems = orderItemMapper.listByOrderId(orderId);
        jdbcTemplate.update("UPDATE order_item SET refunded_quantity = quantity, refunded_amount = total_amount WHERE order_id = ?", orderId);
        jdbcTemplate.update("UPDATE order_sub SET refunded_amount = payable_amount, status = 'REFUNDED' WHERE order_id = ?", orderId);
        fulfillmentMapper.setMainStatus(orderId, "REFUNDED");
        // 未发货的实物商品回补已售库存
        for (OrderItem item : refundItems) {
            if ("VIRTUAL".equals(item.getProductType()) || item.getSkuId() == null) continue;
            int shipped = item.getShippedQuantity() == null ? 0 : item.getShippedQuantity();
            int alreadyRefunded = item.getRefundedQuantity() == null ? 0 : item.getRefundedQuantity();
            int qty = (item.getQuantity() == null ? 0 : item.getQuantity()) - alreadyRefunded;
            if (shipped == 0 && qty > 0) {
                inventoryService.restoreSold(item.getSkuId(), qty, "ORDER_ITEM", item.getId(), "管理员强制退款回补库存");
            }
        }
        // 财务联动：逐子单冲销佣金、关闭/调整结算单，并写退款记录（与售后同一收口）
        List<Map<String, Object>> subRows = jdbcTemplate.queryForList(
                "SELECT id, payable_amount AS payableAmount, refunded_amount AS refundedAmount FROM order_sub WHERE order_id = ?", orderId);
        for (Map<String, Object> subRow : subRows) {
            Long subId = ((Number) subRow.get("id")).longValue();
            List<OrderItem> subItems = refundItems.stream()
                    .filter(it -> subId.equals(it.getSubOrderId())).toList();
            for (OrderItem item : subItems) {
                BigDecimal itemTotal = item.getTotalAmount() == null ? BigDecimal.ZERO : item.getTotalAmount();
                BigDecimal itemRefunded = item.getRefundedAmount() == null ? BigDecimal.ZERO : item.getRefundedAmount();
                BigDecimal refundAmt = itemTotal.subtract(itemRefunded).max(BigDecimal.ZERO);
                String refundNo = "ADMINRF" + System.currentTimeMillis() + Math.abs(RANDOM.nextInt(9000) + 1000);
                jdbcTemplate.update("""
                        INSERT INTO aftersale(after_sale_no, order_id, sub_order_id, shop_id, order_item_id, user_id,
                                              type, quantity, refund_amount, reason, status, completed_at, platform_time,
                                              platform_operator_id, platform_result, platform_remark)
                        VALUES(?, ?, ?, ?, ?, ?, 'REFUND_ONLY', ?, ?, '管理员强制退款', 'REFUNDED', NOW(), NOW(), ?, 'APPROVE', ?)
                        """, refundNo, orderId, subId, item.getShopId(), item.getId(), order.getUserId(),
                        item.getQuantity(), refundAmt, adminId, r);
                Long afterSaleId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
                jdbcTemplate.update("""
                        INSERT INTO refund_record(refund_no, after_sale_id, order_id, sub_order_id, user_id, amount,
                                                  type, channel, status, operator_type, operator_id, remark)
                        VALUES(?, ?, ?, ?, ?, ?, 'PLATFORM', 'WALLET', 'SUCCESS', 'PLATFORM', ?, ?)
                        """, "RF" + refundNo, afterSaleId, orderId, subId, order.getUserId(), refundAmt, adminId,
                        "管理员强制退款：" + r);
                financeService.onOrderItemRefunded(subId, item.getId(), "PLATFORM", adminId, afterSaleId, null);
            }
            financeService.onAfterSaleClosed(subId);
        }
        walletService.refundForOrder(orderId, order.getUserId(), remaining,
                "ADMINREF-" + order.getOrderNo(), "管理员强制退款入账：" + order.getOrderNo() + "；" + r);
        log(orderId, null, from, "REFUNDED", "ADMIN", adminId, "强制退款：" + r);
        operationService.notify(order.getUserId(), "ORDER", "订单已强制退款",
                "订单 " + order.getOrderNo() + " 已由平台强制退款 ¥" + remaining.setScale(2, RoundingMode.HALF_UP)
                        + "，原因：" + r, "ORDER", orderId);
        auditService.record("ORDER_FORCE_REFUND", "ORDER", orderId,
                "orderNo=" + order.getOrderNo() + ", amount=" + remaining + ", reason=" + r,
                WebUtils.currentIp());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderId", orderId);
        out.put("refundAmount", remaining.setScale(2, RoundingMode.HALF_UP));
        out.put("detail", detailById(orderId));
        return out;
    }

    /** 供定时任务查询已超时的待支付订单 */
    public List<OrderMain> findExpiredPendingOrders() {
        return orderMainMapper.findExpiredPending(LocalDateTime.now());
    }

    // ==================================================================
    // 内部：购物车勾选校验 / 分组计算
    // ==================================================================

    private List<CartItem> resolveCheckoutItems(Long userId, List<Long> itemIds) {
        List<CartItem> all = cartMapper.listByUser(userId);
        List<CartItem> selected = new ArrayList<>();
        if (itemIds != null && !itemIds.isEmpty()) {
            Map<Long, CartItem> map = new LinkedHashMap<>();
            for (CartItem c : all) map.put(c.getId(), c);
            Set<Long> seen = new HashSet<>();
            for (Long id : itemIds) {
                if (!seen.add(id)) continue;
                CartItem c = map.get(id);
                if (c == null) {
                    throw new BusinessException(404, "结算商品不存在或已从购物车移除，请返回购物车重试");
                }
                selected.add(c);
            }
        } else {
            for (CartItem c : all) {
                if (Boolean.TRUE.equals(c.getChecked())) selected.add(c);
            }
        }
        if (selected.isEmpty()) {
            throw new BusinessException("请先选择要结算的商品");
        }
        for (CartItem c : selected) {
            if (!"OPEN".equals(c.getShopStatus())) {
                throw new BusinessException("店铺「" + c.getShopName() + "」暂停营业，无法结算");
            }
            if (!"ON_SALE".equals(c.getSpuStatus())) {
                throw new BusinessException("商品「" + c.getSpuName() + "」已下架，无法结算");
            }
            if (!"ACTIVE".equals(c.getSkuStatus())) {
                throw new BusinessException("商品「" + c.getSpuName() + "」规格已失效，无法结算");
            }
            if (c.getQuantity() == null || c.getQuantity() < 1 || c.getQuantity() > MAX_QUANTITY) {
                throw new BusinessException("商品「" + c.getSpuName() + "」购买数量不合法");
            }
            int available = c.getAvailable() == null ? 0 : c.getAvailable();
            if (isCardKey(c)) {
                available = (int) Math.min(available, cardKeyService.countAvailable(c.getSkuId()));
            }
            if (available < c.getQuantity()) {
                throw new BusinessException("商品「" + c.getSpuName() + "」库存不足，当前可购买 " + Math.max(available, 0) + " 件");
            }
            if (c.getPrice() == null) {
                throw new BusinessException("商品「" + c.getSpuName() + "」价格异常，无法结算");
            }
        }
        return selected;
    }

    private List<ShopGroup> groupAndCalculate(List<CartItem> items, String regionCode) {
        Map<Long, ShopGroup> map = new LinkedHashMap<>();
        for (CartItem c : items) {
            ShopGroup g = map.computeIfAbsent(c.getShopId(), k -> {
                ShopGroup sg = new ShopGroup();
                sg.shopId = k;
                sg.shopName = c.getShopName();
                return sg;
            });
            g.items.add(c);
            BigDecimal subtotal = c.getPrice().multiply(BigDecimal.valueOf(c.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            g.goodsAmount = g.goodsAmount.add(subtotal);
        }
        for (ShopGroup g : map.values()) {
            g.goodsAmount = g.goodsAmount.setScale(2, RoundingMode.HALF_UP);
            g.freightAmount = calcShopFreight(g, regionCode);
        }
        return new ArrayList<>(map.values());
    }

    /** 按运费模板聚合计算单店铺运费：实体商品合并计件/计重并判断满额包邮；虚拟商品不计运费 */
    private BigDecimal calcShopFreight(ShopGroup g, String regionCode) {
        Map<Long, long[]> pieces = new LinkedHashMap<>();
        Map<Long, long[]> weights = new LinkedHashMap<>();
        Map<Long, BigDecimal> amounts = new LinkedHashMap<>();
        for (CartItem c : g.items) {
            if ("VIRTUAL".equals(c.getProductType())) continue;
            if (c.getFreightTemplateId() == null) {
                throw new BusinessException("商品「" + c.getSpuName() + "」未配置运费模板，暂无法结算");
            }
            long qty = c.getQuantity();
            long weight = c.getWeightGrams() == null ? 0 : c.getWeightGrams();
            pieces.computeIfAbsent(c.getFreightTemplateId(), k -> new long[1])[0] += qty;
            weights.computeIfAbsent(c.getFreightTemplateId(), k -> new long[1])[0] += qty * weight;
            BigDecimal subtotal = c.getPrice().multiply(BigDecimal.valueOf(qty));
            amounts.merge(c.getFreightTemplateId(), subtotal, BigDecimal::add);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Long tplId : amounts.keySet()) {
            try {
                BigDecimal fee = freightService.calculate(tplId, regionCode,
                        (int) pieces.get(tplId)[0], (int) weights.get(tplId)[0], amounts.get(tplId));
                total = total.add(fee);
            } catch (BusinessException e) {
                throw new BusinessException("店铺「" + g.shopName + "」运费计算失败：" + e.getMessage());
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    // ==================================================================
    // 内部：视图组装
    // ==================================================================

    private Map<String, Object> buildPreviewView(List<ShopGroup> groups, String regionCode, Long addressId,
                                                 Map<String, Object> coupon, Map<Long, BigDecimal> shopDiscounts,
                                                 BigDecimal couponDiscount) {
        List<Map<String, Object>> shopViews = new ArrayList<>();
        BigDecimal totalGoods = BigDecimal.ZERO;
        BigDecimal totalFreight = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        int totalQuantity = 0;
        int totalItems = 0;
        for (ShopGroup g : groups) {
            List<Map<String, Object>> itemViews = new ArrayList<>();
            int qtySum = 0;
            int physicalCount = 0;
            for (CartItem c : g.items) {
                boolean virtual = "VIRTUAL".equals(c.getProductType());
                Map<String, Object> iv = new LinkedHashMap<>();
                iv.put("cartItemId", c.getId());
                iv.put("shopId", c.getShopId());
                iv.put("shopName", c.getShopName());
                iv.put("spuId", c.getSpuId());
                iv.put("skuId", c.getSkuId());
                iv.put("spuName", c.getSpuName());
                iv.put("subtitle", c.getSubtitle());
                iv.put("image", c.getSkuImage() != null && !c.getSkuImage().isBlank() ? c.getSkuImage() : c.getMainImage());
                iv.put("skuCode", c.getSkuCode());
                iv.put("spec", parseSpec(c.getSpecJson()));
                iv.put("price", c.getPrice().setScale(2, RoundingMode.HALF_UP));
                iv.put("quantity", c.getQuantity());
                iv.put("subtotal", c.getPrice().multiply(BigDecimal.valueOf(c.getQuantity()))
                        .setScale(2, RoundingMode.HALF_UP));
                iv.put("productType", c.getProductType());
                iv.put("virtual", virtual);
                iv.put("cardKey", isCardKey(c));
                itemViews.add(iv);
                qtySum += c.getQuantity();
                if (!virtual) physicalCount++;
            }
            BigDecimal shopDiscount = shopDiscounts == null ? BigDecimal.ZERO
                    : shopDiscounts.getOrDefault(g.shopId, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal payable = g.goodsAmount.add(g.freightAmount).subtract(shopDiscount).setScale(2, RoundingMode.HALF_UP);
            if (payable.compareTo(new BigDecimal("0.01")) < 0) payable = new BigDecimal("0.01");
            Map<String, Object> sv = new LinkedHashMap<>();
            sv.put("shopId", g.shopId);
            sv.put("shopName", g.shopName);
            sv.put("items", itemViews);
            sv.put("itemCount", g.items.size());
            sv.put("totalQuantity", qtySum);
            sv.put("physicalCount", physicalCount);
            sv.put("goodsAmount", g.goodsAmount);
            sv.put("freightAmount", g.freightAmount);
            sv.put("couponAmount", shopDiscount);
            sv.put("payableAmount", payable);
            shopViews.add(sv);
            totalGoods = totalGoods.add(g.goodsAmount);
            totalFreight = totalFreight.add(g.freightAmount);
            totalDiscount = totalDiscount.add(shopDiscount);
            totalQuantity += qtySum;
            totalItems += g.items.size();
        }
        totalGoods = totalGoods.setScale(2, RoundingMode.HALF_UP);
        totalFreight = totalFreight.setScale(2, RoundingMode.HALF_UP);
        totalDiscount = totalDiscount.setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> couponView = null;
        if (coupon != null) {
            couponView = new LinkedHashMap<>();
            couponView.put("userCouponId", coupon.get("userCouponId"));
            couponView.put("couponName", coupon.get("couponName"));
            couponView.put("couponType", coupon.get("couponType"));
            couponView.put("discount", totalDiscount);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("addressId", addressId);
        result.put("regionCode", regionCode == null ? "" : regionCode);
        result.put("shops", shopViews);
        result.put("shopCount", shopViews.size());
        result.put("itemCount", totalItems);
        result.put("totalQuantity", totalQuantity);
        result.put("totalGoodsAmount", totalGoods);
        result.put("totalFreightAmount", totalFreight);
        result.put("couponDiscount", totalDiscount);
        result.put("coupon", couponView);
        result.put("userCouponId", coupon == null ? null : coupon.get("userCouponId"));
        result.put("payableAmount", totalGoods.add(totalFreight).subtract(totalDiscount).setScale(2, RoundingMode.HALF_UP)
                .max(new BigDecimal("0.01")));
        result.put("payTimeoutMinutes", configInt("order.pay_timeout_minutes", 30));
        return result;
    }

    /** 将优惠券按店铺分摊结果做上限保护，确保每个子单至少保留 0.01 元实付 */
    private Map<Long, BigDecimal> normalizeShopDiscounts(List<ShopGroup> groups, Map<String, Object> coupon) {
        Map<Long, BigDecimal> out = new LinkedHashMap<>();
        if (coupon == null) return out;
        Map<?, ?> raw = (Map<?, ?>) coupon.get("shopDiscounts");
        if (raw == null) return out;
        for (ShopGroup g : groups) {
            Object v = raw.get(g.shopId);
            BigDecimal d = BigDecimal.ZERO;
            if (v instanceof BigDecimal bd) d = bd;
            else if (v != null) d = new BigDecimal(v.toString());
            BigDecimal max = g.goodsAmount.add(g.freightAmount).subtract(new BigDecimal("0.01")).max(BigDecimal.ZERO);
            if (d.compareTo(max) > 0) d = max;
            out.put(g.shopId, d.setScale(2, RoundingMode.HALF_UP).max(BigDecimal.ZERO));
        }
        return out;
    }

    private BigDecimal sumDiscounts(Map<Long, BigDecimal> discounts) {
        BigDecimal total = BigDecimal.ZERO;
        if (discounts != null) {
            for (BigDecimal v : discounts.values()) total = total.add(v == null ? BigDecimal.ZERO : v);
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /** 将店铺级优惠金额按商品小计比例分摊到订单明细（尾差归入最后一条明细） */
    private Map<Long, BigDecimal> allocateItemCoupons(ShopGroup g, BigDecimal subDiscount) {
        Map<Long, BigDecimal> res = new LinkedHashMap<>();
        BigDecimal discount = subDiscount == null ? BigDecimal.ZERO : subDiscount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = discount;
        BigDecimal goods = g.goodsAmount == null ? BigDecimal.ZERO : g.goodsAmount;
        for (int i = 0; i < g.items.size(); i++) {
            CartItem ci = g.items.get(i);
            BigDecimal itemTotal = ci.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal part = BigDecimal.ZERO;
            if (remaining.signum() > 0 && goods.signum() > 0) {
                if (i == g.items.size() - 1) {
                    part = remaining.min(itemTotal);
                } else {
                    part = discount.multiply(itemTotal).divide(goods, 2, RoundingMode.HALF_UP)
                            .min(remaining).min(itemTotal).max(BigDecimal.ZERO);
                    remaining = remaining.subtract(part);
                }
            }
            res.put(ci.getId(), part.setScale(2, RoundingMode.HALF_UP));
        }
        return res;
    }

    private Map<String, Object> buildSummary(OrderMain o) {
        List<OrderSub> subs = orderSubMapper.listByOrderId(o.getId());
        List<OrderItem> items = orderItemMapper.listByOrderId(o.getId());
        Map<Long, List<OrderItem>> bySub = new LinkedHashMap<>();
        int totalQty = 0;
        for (OrderItem it : items) {
            bySub.computeIfAbsent(it.getSubOrderId(), k -> new ArrayList<>()).add(it);
            totalQty += it.getQuantity();
        }
        List<Map<String, Object>> shopViews = new ArrayList<>();
        for (OrderSub s : subs) {
            Map<String, Object> sv = new LinkedHashMap<>();
            sv.put("subOrderId", s.getId());
            sv.put("subOrderNo", s.getSubOrderNo());
            sv.put("shopId", s.getShopId());
            sv.put("shopName", s.getShopName());
            sv.put("status", s.getStatus());
            List<Map<String, Object>> ivs = new ArrayList<>();
            for (OrderItem it : bySub.getOrDefault(s.getId(), List.of())) {
                Map<String, Object> iv = new LinkedHashMap<>();
                iv.put("id", it.getId());
                iv.put("spuId", it.getSpuId());
                iv.put("skuId", it.getSkuId());
                iv.put("spuName", it.getSpuName());
                iv.put("imageUrl", it.getImageUrl());
                iv.put("spec", parseSpec(it.getSpecJson()));
                iv.put("productType", it.getProductType());
                iv.put("unitPrice", it.getUnitPrice());
                iv.put("quantity", it.getQuantity());
                iv.put("totalAmount", it.getTotalAmount());
                ivs.add(iv);
            }
            sv.put("items", ivs);
            shopViews.add(sv);
        }
        Map<String, Object> m = baseOrderView(o);
        m.put("shopCount", subs.size());
        m.put("itemCount", items.size());
        m.put("totalQuantity", totalQty);
        m.put("shops", shopViews);
        return m;
    }

    private Map<String, Object> buildDetail(OrderMain o) {
        List<OrderSub> subs = orderSubMapper.listByOrderId(o.getId());
        List<OrderItem> items = orderItemMapper.listByOrderId(o.getId());
        Map<Long, List<OrderItem>> bySub = new LinkedHashMap<>();
        for (OrderItem it : items) {
            bySub.computeIfAbsent(it.getSubOrderId(), k -> new ArrayList<>()).add(it);
        }
        // 卡密发放结果按订单明细分组
        Map<Long, List<Map<String, Object>>> cardsByItem = new LinkedHashMap<>();
        for (Map<String, Object> cv : orderCardMapper.listCardViewsByOrder(o.getId())) {
            Long itemId = toLong(cv.get("orderItemId"));
            if (itemId == null) continue;
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", cv.get("id"));
            c.put("cardContent", cv.get("cardContent"));
            c.put("usedAt", cv.get("usedAt"));
            cardsByItem.computeIfAbsent(itemId, k -> new ArrayList<>()).add(c);
        }
        // 虚拟商品交付记录
        Map<Long, Map<String, Object>> virtualByItem = new LinkedHashMap<>();
        for (OrderVirtualDelivery vd : fulfillmentMapper.listVirtualByOrder(o.getId())) {
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("id", vd.getId());
            vm.put("deliveryType", vd.getDeliveryType());
            vm.put("deliveryContent", vd.getDeliveryContent());
            vm.put("status", vd.getStatus());
            vm.put("deliveredAt", vd.getDeliveredAt());
            virtualByItem.put(vd.getOrderItemId(), vm);
        }
        // 包裹与物流轨迹
        Map<Long, OrderItem> itemById = new LinkedHashMap<>();
        for (OrderItem it : items) itemById.put(it.getId(), it);
        List<Map<String, Object>> allDeliveries = new ArrayList<>();
        Map<Long, List<Map<String, Object>>> deliveriesBySub = new LinkedHashMap<>();
        for (OrderDelivery d : fulfillmentMapper.listDeliveriesByOrder(o.getId())) {
            Map<String, Object> dm = buildDeliveryView(d, itemById);
            deliveriesBySub.computeIfAbsent(d.getSubOrderId(), k -> new ArrayList<>()).add(dm);
            allDeliveries.add(dm);
        }
        // 该订单的售后单
        List<Map<String, Object>> aftersaleViews = new ArrayList<>();
        Map<Long, List<Map<String, Object>>> aftersalesByItem = new LinkedHashMap<>();
        for (AfterSale a : aftersaleMapper.listByOrderId(o.getId())) {
            Map<String, Object> am = buildAftersaleView(a);
            aftersaleViews.add(am);
            aftersalesByItem.computeIfAbsent(a.getOrderItemId(), k -> new ArrayList<>()).add(am);
        }
        List<Map<String, Object>> subViews = new ArrayList<>();
        for (OrderSub s : subs) {
            Map<String, Object> sv = new LinkedHashMap<>();
            sv.put("id", s.getId());
            sv.put("orderId", s.getOrderId());
            sv.put("orderNo", s.getOrderNo());
            sv.put("subOrderNo", s.getSubOrderNo());
            sv.put("shopId", s.getShopId());
            sv.put("shopName", s.getShopName());
            sv.put("status", s.getStatus());
            sv.put("statusText", subStatusText(s.getStatus()));
            sv.put("goodsAmount", s.getGoodsAmount());
            sv.put("freightAmount", s.getFreightAmount());
            sv.put("couponAmount", s.getCouponAmount() == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : s.getCouponAmount());
            sv.put("payableAmount", s.getPayableAmount());
            sv.put("refundedAmount", s.getRefundedAmount());
            sv.put("shippedAt", s.getShippedAt());
            sv.put("completedAt", s.getCompletedAt());
            sv.put("deliveries", deliveriesBySub.getOrDefault(s.getId(), List.of()));
            sv.put("canConfirmReceipt", "SHIPPED".equals(s.getStatus()));
            List<Map<String, Object>> ivs = new ArrayList<>();
            for (OrderItem it : bySub.getOrDefault(s.getId(), List.of())) {
                Map<String, Object> iv = new LinkedHashMap<>();
                iv.put("id", it.getId());
                iv.put("orderId", it.getOrderId());
                iv.put("subOrderId", it.getSubOrderId());
                iv.put("shopId", it.getShopId());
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
                iv.put("couponAmount", it.getCouponAmount() == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : it.getCouponAmount());
                int shippedQty = it.getShippedQuantity() == null ? 0 : it.getShippedQuantity();
                int refundedQty = it.getRefundedQuantity() == null ? 0 : it.getRefundedQuantity();
                iv.put("shippedQuantity", shippedQty);
                iv.put("refundedQuantity", refundedQty);
                iv.put("refundedAmount", it.getRefundedAmount());
                iv.put("cards", cardsByItem.getOrDefault(it.getId(), List.of()));
                iv.put("virtualDelivery", virtualByItem.get(it.getId()));
                iv.put("aftersales", aftersalesByItem.getOrDefault(it.getId(), List.of()));
                iv.put("canApplyAftersale", Set.of("PAID", "SHIPPED", "COMPLETED").contains(s.getStatus())
                        && refundedQty + activeAftersaleQty(aftersalesByItem.getOrDefault(it.getId(), List.of())) < it.getQuantity()
                        && !("VIRTUAL".equals(it.getProductType())
                        && ("CARD_KEY".equals(it.getVirtualDeliveryType()) || "REDEEM_CODE".equals(it.getVirtualDeliveryType()))));
                ivs.add(iv);
            }
            sv.put("items", ivs);
            subViews.add(sv);
        }

        List<Map<String, Object>> payments = new ArrayList<>();
        for (PaymentRecord p : paymentMapper.listByOrderId(o.getId())) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", p.getId());
            pm.put("paymentNo", p.getPaymentNo());
            pm.put("method", p.getMethod());
            pm.put("methodText", switch (p.getMethod() == null ? "" : p.getMethod()) {
                case "WALLET" -> "喵币支付";
                case "WECHAT" -> "微信支付";
                case "ALIPAY" -> "支付宝支付";
                default -> "喵币钱包";
            });
            pm.put("amount", p.getAmount());
            pm.put("status", p.getStatus());
            pm.put("statusText", paymentStatusText(p.getStatus()));
            pm.put("channelTxnNo", p.getChannelTxnNo());
            pm.put("payerName", p.getPayerName());
            pm.put("remark", p.getRemark());
            pm.put("paidAt", p.getPaidAt());
            pm.put("reviewedAt", p.getReviewedAt());
            pm.put("reviewRemark", p.getReviewRemark());
            pm.put("createdAt", p.getCreatedAt());
            payments.add(pm);
        }
        List<Map<String, Object>> logs = new ArrayList<>();
        for (OrderStatusLog l : statusLogMapper.listByOrderId(o.getId())) {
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

        Map<String, Object> m = baseOrderView(o);
        Map<String, Object> receiver = new LinkedHashMap<>();
        receiver.put("name", o.getReceiverName());
        receiver.put("phone", o.getReceiverPhone());
        receiver.put("provinceCode", o.getReceiverProvinceCode());
        receiver.put("region", o.getReceiverRegion());
        receiver.put("address", o.getReceiverAddress());
        receiver.put("fullAddress", withRegion(o.getReceiverRegion(), o.getReceiverAddress()));
        m.put("receiver", receiver);
        m.put("subOrders", subViews);
        m.put("deliveries", allDeliveries);
        m.put("aftersales", aftersaleViews);
        List<Map<String, Object>> refundViews = new ArrayList<>();
        for (RefundRecord r : aftersaleMapper.listRefundsByOrder(o.getId())) {
            Map<String, Object> rm = new LinkedHashMap<>();
            rm.put("id", r.getId());
            rm.put("refundNo", r.getRefundNo());
            rm.put("afterSaleId", r.getAfterSaleId());
            rm.put("amount", r.getAmount());
            rm.put("type", r.getType());
            rm.put("channel", r.getChannel());
            rm.put("status", r.getStatus());
            rm.put("remark", r.getRemark());
            rm.put("createdAt", r.getCreatedAt());
            refundViews.add(rm);
        }
        m.put("refunds", refundViews);
        m.put("autoConfirmDays", configInt("order.auto_confirm_days", 7));
        m.put("payments", payments);
        m.put("statusLogs", logs);
        long remaining = 0;
        if ("PENDING_PAYMENT".equals(o.getStatus()) && o.getPayTimeoutAt() != null) {
            remaining = Math.max(0, Duration.between(LocalDateTime.now(), o.getPayTimeoutAt()).getSeconds());
        }
        m.put("remainingSeconds", remaining);
        return m;
    }

    private Map<String, Object> baseOrderView(OrderMain o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("status", o.getStatus());
        m.put("statusText", statusText(o.getStatus()));
        m.put("goodsAmount", o.getGoodsAmount());
        m.put("freightAmount", o.getFreightAmount());
        m.put("payableAmount", o.getPayableAmount());
        m.put("paidAmount", o.getPaidAmount());
        m.put("refundedAmount", o.getRefundedAmount());
        m.put("paymentMethod", o.getPaymentMethod());
        m.put("paymentMethodText", o.getPaymentMethod() == null ? null
                : switch (o.getPaymentMethod()) {
                        case "WALLET" -> "喵币支付";
                    case "WECHAT" -> "微信支付";
                    case "ALIPAY" -> "支付宝支付";
                    default -> "喵币钱包";
                });
        m.put("buyerRemark", o.getBuyerRemark());
        m.put("payTimeoutAt", o.getPayTimeoutAt());
        m.put("paidAt", o.getPaidAt());
        m.put("cancelledAt", o.getCancelledAt());
        m.put("cancelReason", o.getCancelReason());
        m.put("createdAt", o.getCreatedAt());
        m.put("updatedAt", o.getUpdatedAt());
        return m;
    }

    private void log(Long orderId, Long subOrderId, String from, String to, String operatorType, Long operatorId, String remark) {
        OrderStatusLog l = new OrderStatusLog();
        l.setOrderId(orderId);
        l.setSubOrderId(subOrderId);
        l.setFromStatus(from);
        l.setToStatus(to);
        l.setOperatorType(operatorType);
        l.setOperatorId(operatorId);
        l.setRemark(remark != null && remark.length() > 255 ? remark.substring(0, 255) : remark);
        statusLogMapper.insert(l);
    }

    // ==================================================================
    // 工具
    // ==================================================================

    public String generateOrderNo() {
        for (int i = 0; i < 5; i++) {
            String no = "MM" + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
            if (orderMainMapper.findByOrderNo(no) == null) return no;
        }
        throw new BusinessException(500, "订单号生成失败，请重试");
    }

    public String generatePaymentNo() {
        return "PAY" + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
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

    private boolean isCardKey(CartItem c) {
        return "VIRTUAL".equals(c.getProductType())
                && ("CARD_KEY".equals(c.getVirtualDeliveryType()) || "REDEEM_CODE".equals(c.getVirtualDeliveryType()));
    }

private String withRegion(String region, String address) {
        String r = region == null ? "" : region.trim();
        String a = address == null ? "" : address.trim();
        if (r.isEmpty()) return a;
        if (a.startsWith(r)) return a;
        return a.isEmpty() ? r : r + " " + a;
    }

    private String joinRegion(String province, String city, String district) {
        StringBuilder sb = new StringBuilder();
        if (province != null) sb.append(province);
        if (city != null && !city.isBlank()) sb.append(city);
        if (district != null && !district.isBlank()) sb.append(district);
        return sb.toString();
    }

    private Map<String, Object> parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Long parseLong(Object v) {
        if (v == null) return null;
        try {
            return Long.valueOf(v.toString());
        } catch (Exception e) {
            throw new BusinessException("参数格式错误");
        }
    }

    private Long toLong(Object v) {
        return v == null ? null : Long.valueOf(v.toString());
    }

    private List<Long> parseIds(Object raw) {
        if (!(raw instanceof List<?> list)) return null;
        List<Long> ids = new ArrayList<>();
        for (Object o : list) {
            if (o != null) ids.add(parseLong(o));
        }
        return ids;
    }

    public static String statusText(String status) {
        if (status == null) return "";
        return switch (status) {
            case "PENDING_PAYMENT" -> "待支付";
            case "PAID" -> "已支付";
            case "SHIPPED" -> "已发货";
            case "COMPLETED" -> "已完成";
            case "REFUNDED" -> "已退款";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    public static String subStatusText(String status) {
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

    private int activeAftersaleQty(List<Map<String, Object>> list) {
        int sum = 0;
        for (Map<String, Object> m : list) {
            Object st = m.get("status");
            if (st != null && Set.of("PENDING", "WAIT_RETURN", "RETURNED", "REJECTED", "PLATFORM").contains(st.toString())) {
                Object q = m.get("quantity");
                if (q instanceof Number n) sum += n.intValue();
            }
        }
        return sum;
    }

    private Map<String, Object> buildDeliveryView(OrderDelivery d, Map<Long, OrderItem> itemById) {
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
        List<Map<String, Object>> diViews = new ArrayList<>();
        for (OrderDeliveryItem di : fulfillmentMapper.listDeliveryItems(d.getId())) {
            OrderItem it = itemById.get(di.getOrderItemId());
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("orderItemId", di.getOrderItemId());
            im.put("quantity", di.getQuantity());
            im.put("spuName", it == null ? "" : it.getSpuName());
            im.put("imageUrl", it == null ? null : it.getImageUrl());
            im.put("spec", it == null ? Map.of() : parseSpec(it.getSpecJson()));
            diViews.add(im);
        }
        dm.put("items", diViews);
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

    private Map<String, Object> buildAftersaleView(AfterSale a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("afterSaleNo", a.getAfterSaleNo());
        m.put("orderId", a.getOrderId());
        m.put("subOrderId", a.getSubOrderId());
        m.put("shopId", a.getShopId());
        m.put("orderItemId", a.getOrderItemId());
        m.put("type", a.getType());
        m.put("typeText", AftersaleService.typeText(a.getType()));
        m.put("status", a.getStatus());
        m.put("statusText", AftersaleService.statusText(a.getStatus()));
        m.put("quantity", a.getQuantity());
        m.put("refundAmount", a.getRefundAmount());
        m.put("reason", a.getReason());
        m.put("description", a.getDescription());
        m.put("evidence", a.getEvidence());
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
        return m;
    }

    private String paymentStatusText(String status) {
        if (status == null) return "";
        return switch (status) {
            case "PENDING" -> "待审核";
            case "SUCCESS" -> "支付成功";
            case "FAILED" -> "审核驳回";
            case "CANCELLED" -> "已取消";
            default -> status;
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

    private static class ShopGroup {
        Long shopId;
        String shopName;
        List<CartItem> items = new ArrayList<>();
        BigDecimal goodsAmount = BigDecimal.ZERO;
        BigDecimal freightAmount = BigDecimal.ZERO;
    }
}
