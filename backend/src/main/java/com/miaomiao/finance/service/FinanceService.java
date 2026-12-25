package com.miaomiao.finance.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.audit.service.AuditService;
import com.miaomiao.config.PlatformConfigService;
import com.miaomiao.finance.entity.*;
import com.miaomiao.finance.mapper.FinanceMapper;
import com.miaomiao.order.entity.OrderItem;
import com.miaomiao.order.entity.OrderMain;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 阶段 6 财务：佣金规则与快照、商家结算、提现、资金流水、平台对账。
 */
@Service
@RequiredArgsConstructor
public class FinanceService {

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final BigDecimal DEFAULT_RATE = new BigDecimal("0.0500");
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final FinanceMapper mapper;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformConfigService platformConfigService;
    private final ShopMapper shopMapper;
    private final ShopAccessService shopAccess;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;

    // ==================================================================
    // 一、佣金规则
    // ==================================================================

    public List<Map<String, Object>> listRules() {
        return jdbcTemplate.queryForList("""
                SELECT r.id, r.name, r.scope_type AS scopeType, r.scope_id AS scopeId,
                       CASE r.scope_type
                           WHEN 'GLOBAL' THEN '全平台'
                           WHEN 'CATEGORY' THEN COALESCE(c.name, CONCAT('类目#', r.scope_id))
                           WHEN 'SHOP' THEN COALESCE(s.shop_name, CONCAT('店铺#', r.scope_id))
                           ELSE r.scope_type END AS scopeName,
                       r.rate, r.priority, r.enabled, r.remark,
                       r.created_at AS createdAt, r.updated_at AS updatedAt
                FROM commission_rule r
                LEFT JOIN product_category c ON r.scope_type = 'CATEGORY' AND c.id = r.scope_id
                LEFT JOIN shop s ON r.scope_type = 'SHOP' AND s.id = r.scope_id
                ORDER BY r.priority DESC, r.id DESC
                """);
    }

    @Transactional
    public Map<String, Object> createRule(Long adminId, Map<String, Object> body) {
        CommissionRule rule = parseRule(body, null);
        rule.setCreatedBy(adminId);
        mapper.insertRule(rule);
        return findRuleView(rule.getId());
    }

    @Transactional
    public Map<String, Object> updateRule(Long adminId, Long id, Map<String, Object> body) {
        CommissionRule existing = mapper.findRuleById(id);
        if (existing == null) throw new BusinessException(404, "佣金规则不存在");
        CommissionRule rule = parseRule(body, existing);
        rule.setId(id);
        mapper.updateRule(rule);
        return findRuleView(id);
    }

    private Map<String, Object> findRuleView(Long id) {
        for (Map<String, Object> m : listRules()) {
            if (id.equals(((Number) m.get("id")).longValue())) return m;
        }
        throw new BusinessException(404, "佣金规则不存在");
    }

    private CommissionRule parseRule(Map<String, Object> body, CommissionRule existing) {
        if (body == null) throw new BusinessException("参数不能为空");
        String name = trim(body.get("name"));
        if (name == null || name.length() > 100) throw new BusinessException("请填写不超过 100 个字符的规则名称");
        String scopeType = trim(body.get("scopeType"));
        scopeType = scopeType == null ? "GLOBAL" : scopeType.toUpperCase();
        if (!Set.of("GLOBAL", "CATEGORY", "SHOP").contains(scopeType)) {
            throw new BusinessException("规则范围只能为 GLOBAL / CATEGORY / SHOP");
        }
        Long scopeId = null;
        if (!"GLOBAL".equals(scopeType)) {
            scopeId = parseLong(body.get("scopeId"));
            if (scopeId == null) throw new BusinessException("按类目/按店铺的规则必须指定 scopeId");
            String table = "CATEGORY".equals(scopeType) ? "product_category" : "shop";
            Integer cnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ?", Integer.class, scopeId);
            if (cnt == null || cnt == 0) throw new BusinessException("指定的类目或店铺不存在");
        }
        BigDecimal rate;
        try {
            rate = new BigDecimal(String.valueOf(body.get("rate")).trim());
        } catch (Exception e) {
            throw new BusinessException("佣金比例格式不正确，请使用小数（如 0.05 表示 5%）");
        }
        if (rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new BusinessException("佣金比例必须在 0 ~ 1 之间（0.05 表示 5%）");
        }
        rate = rate.setScale(4, RoundingMode.HALF_UP);
        Integer priority = parseInt(body.get("priority"));
        if (priority == null) priority = existing != null && existing.getPriority() != null ? existing.getPriority() : 0;
        boolean enabled = body.get("enabled") == null
                ? (existing == null || !Boolean.FALSE.equals(existing.getEnabled()))
                : Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        String remark = trim(body.get("remark"));
        if (remark != null && remark.length() > 255) throw new BusinessException("备注不能超过 255 个字符");

        CommissionRule rule = new CommissionRule();
        rule.setName(name);
        rule.setScopeType(scopeType);
        rule.setScopeId(scopeId);
        rule.setRate(rate);
        rule.setPriority(priority);
        rule.setEnabled(enabled);
        rule.setRemark(remark);
        return rule;
    }

    /** 规则匹配：店铺规则 > 类目规则 > 全平台规则；同范围内按 priority 降序、id 降序 */
    private CommissionRule matchRule(Long shopId, Long categoryId) {
        List<CommissionRule> rules = mapper.listEnabledRules();
        for (CommissionRule r : rules) {
            if ("SHOP".equals(r.getScopeType()) && Objects.equals(r.getScopeId(), shopId)) return r;
        }
        for (CommissionRule r : rules) {
            if ("CATEGORY".equals(r.getScopeType()) && Objects.equals(r.getScopeId(), categoryId)) return r;
        }
        for (CommissionRule r : rules) {
            if ("GLOBAL".equals(r.getScopeType())) return r;
        }
        return null;
    }

    // ==================================================================
    // 二、佣金快照（支付成功时生成）
    // ==================================================================

    @Transactional
    public void onOrderPaid(OrderMain order, List<OrderItem> items) {
        Set<Long> subIds = new LinkedHashSet<>();
        for (OrderItem item : items) {
            subIds.add(item.getSubOrderId());
            if (mapper.findCommissionByItem(item.getId()) != null) continue;
            Long categoryId = findCategoryId(item.getSpuId());
            CommissionRule rule = matchRule(item.getShopId(), categoryId);
            // 优先级：店铺规则 > 类目规则 > 全平台规则 > 类目 commission_rate > 系统配置 platform.commission_rate > 默认 5%
            BigDecimal rate = rule != null && rule.getRate() != null ? rule.getRate() : fallbackRate(categoryId);
            BigDecimal base = nz(item.getTotalAmount()).subtract(nz(item.getCouponAmount())).max(BigDecimal.ZERO);
            BigDecimal commission = base.multiply(rate).setScale(2, RoundingMode.HALF_UP);

            OrderCommission oc = new OrderCommission();
            oc.setOrderId(order.getId());
            oc.setSubOrderId(item.getSubOrderId());
            oc.setShopId(item.getShopId());
            oc.setOrderItemId(item.getId());
            oc.setSpuId(item.getSpuId());
            oc.setCategoryId(categoryId);
            oc.setRuleId(rule == null ? null : rule.getId());
            oc.setRuleName(rule == null ? "默认佣金比例" : rule.getName());
            oc.setRate(rate);
            oc.setBaseAmount(base);
            oc.setCommissionAmount(commission);
            oc.setRefundedBaseAmount(ZERO);
            oc.setRefundedCommissionAmount(ZERO);
            oc.setStatus("PENDING");
            mapper.insertCommission(oc);
        }
        // 支付成功即为每个子订单生成待结算单；虚拟商品自动交付后由系统自动结算，无需管理员逐单审批
        for (Long subId : subIds) {
            MerchantSettlement s = createOrRefreshSettlement(subId, "支付成功生成待结算单");
            if (s != null && allVirtual(subId) && "PENDING".equals(s.getStatus()) && hasOpenAftersale(subId)) {
                s = freezeExistingSettlement(s, "售后纠纷处理中，结算自动冻结");
            }
            if (s != null && allVirtual(subId) && "PENDING".equals(s.getStatus())) {
                settleInternal(s.getId(), 0L, "虚拟商品自动交付，系统自动结算");
            }
        }
    }

    private BigDecimal fallbackRate(Long categoryId) {
        try {
            if (categoryId != null) {
                BigDecimal categoryRate = jdbcTemplate.query(
                        "SELECT commission_rate FROM product_category WHERE id = ?", rs -> rs.next() ? rs.getBigDecimal(1) : null, categoryId);
                if (categoryRate != null && categoryRate.compareTo(BigDecimal.ZERO) > 0) return categoryRate;
            }
        } catch (Exception ignored) { }
        try {
            BigDecimal configured = jdbcTemplate.query(
                    "SELECT config_value FROM system_config WHERE config_key = 'platform.commission_rate'",
                    rs -> rs.next() ? new BigDecimal(rs.getString(1)) : null);
            if (configured != null && configured.compareTo(BigDecimal.ZERO) > 0) return configured;
        } catch (Exception ignored) { }
        return DEFAULT_RATE;
    }

    private Long findCategoryId(Long spuId) {
        try {
            List<Long> rows = jdbcTemplate.queryForList("SELECT category_id FROM product_spu WHERE id = ?", Long.class, spuId);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean allVirtual(Long subId) {
        Integer nonVirtual = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_item WHERE sub_order_id = ? AND product_type <> 'VIRTUAL'", Integer.class, subId);
        return nonVirtual == null || nonVirtual == 0;
    }

    /** 订单取消：作废待结算/冻结结算，佣金置为已放弃，商家不能继续提现 */
    @Transactional
    public void onOrderCancelled(Long orderId) {
        jdbcTemplate.update("UPDATE order_commission SET status = 'WAIVED' WHERE order_id = ? AND status = 'PENDING'", orderId);
        jdbcTemplate.update("""
                UPDATE merchant_settlement
                SET status = 'CANCELLED', settle_amount = 0, commission_amount = 0,
                    remark = CONCAT(COALESCE(remark, ''), '；订单取消，结算单作废'), updated_at = NOW()
                WHERE order_id = ? AND status IN ('PENDING','FROZEN')
                """, orderId);
    }

    // ==================================================================
    // 三、商家结算
    // ==================================================================

    @Transactional
    public void onSubOrderCompleted(Long subId, String operatorType, Long operatorId) {
        MerchantSettlement s = createOrRefreshSettlement(subId, "买家确认收货，自动生成结算单");
        if (s == null) return;
        if (hasOpenAftersale(subId)) {
            freezeExistingSettlement(s, "存在售后纠纷，结算自动冻结，待平台异常处理");
            return;
        }
        if ("PENDING".equals(s.getStatus()) && subIsCompleted(subId)) {
            settleInternal(s.getId(), 0L, "确认收货后系统自动结算（已扣佣金）");
        }
    }

    /** 售后申请时冻结待结算单，管理员只处理异常冻结单 */
    @Transactional
    public void freezeSettlementForSub(Long subId, String reason) {
        MerchantSettlement s = mapper.findSettlementBySub(subId);
        if (s != null && "PENDING".equals(s.getStatus())) {
            freezeExistingSettlement(s, reason == null ? "售后退款处理中，结算自动冻结" : reason);
        }
    }

    private MerchantSettlement freezeExistingSettlement(MerchantSettlement s, String reason) {
        MerchantSettlement locked = mapper.lockSettlement(s.getId());
        if (locked != null && "PENDING".equals(locked.getStatus())) {
            mapper.updateSettlementAmounts(locked.getId(), nz(locked.getGoodsAmount()), nz(locked.getFreightAmount()),
                    nz(locked.getRefundedAmount()), nz(locked.getCommissionAmount()), nz(locked.getSettleAmount()),
                    "FROZEN", reason);
        }
        return mapper.findSettlementBySub(s.getSubOrderId());
    }

    /** 售后关闭/驳回后解冻；若订单已完成且无其它售后，自动结算 */
    @Transactional
    public void onAfterSaleClosed(Long subId) {
        MerchantSettlement s = mapper.findSettlementBySub(subId);
        if (s == null) return;
        // 退款落地后不能把已完成的子单永远卡在 PENDING/FROZEN：无开放售后即刷新金额并自动结算
        if (!hasOpenAftersale(subId) && subIsCompleted(subId)) {
            MerchantSettlement refreshed = createOrRefreshSettlement(subId, "售后已关闭，刷新结算金额");
            if (refreshed != null && "PENDING".equals(refreshed.getStatus())) {
                settleInternal(refreshed.getId(), 0L, "售后关闭后系统自动结算");
            }
        }
    }

    private boolean hasOpenAftersale(Long subId) {
        Integer cnt = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM aftersale WHERE sub_order_id = ?
                  AND status NOT IN ('REFUNDED','CLOSED','CANCELLED','EXCHANGED','REJECTED_FINAL')
                """, Integer.class, subId);
        return cnt != null && cnt > 0;
    }

    private boolean subIsCompleted(Long subId) {
        String st = jdbcTemplate.queryForObject("SELECT status FROM order_sub WHERE id = ?", String.class, subId);
        return "COMPLETED".equals(st);
    }

    private MerchantSettlement createOrRefreshSettlement(Long subId, String remark) {
        List<Map<String, Object>> subs = jdbcTemplate.queryForList("""
                SELECT os.id, os.order_id AS orderId, os.order_no AS orderNo, os.sub_order_no AS subOrderNo,
                       os.shop_id AS shopId, os.shop_name AS shopName, os.status,
                       os.goods_amount AS goodsAmount, os.freight_amount AS freightAmount,
                       os.refunded_amount AS refundedAmount, os.coupon_amount AS couponAmount
                FROM order_sub os WHERE os.id = ? FOR UPDATE
                """, subId);
        if (subs.isEmpty()) return null;
        Map<String, Object> sub = subs.get(0);
        String status = String.valueOf(sub.get("status"));
        MerchantSettlement existing = mapper.findSettlementBySub(subId);
        boolean virtual = allVirtual(subId);
        // 支付成功即生成待结算；取消/全部退款才关闭
        boolean canCreate = Set.of("PAID", "SHIPPED", "COMPLETED").contains(status);
        if (!canCreate) {
            if (existing != null && "PENDING".equals(existing.getStatus())
                    && Set.of("REFUNDED", "CANCELLED").contains(status)) {
                mapper.updateSettlementAmounts(existing.getId(), nz(existing.getGoodsAmount()), nz(existing.getFreightAmount()),
                        nz(existing.getRefundedAmount()), nz(existing.getCommissionAmount()), ZERO,
                        "CANCELLED", "订单已取消或全部退款，结算单关闭");
            }
            return existing;
        }
        BigDecimal goods = nz(toBigDecimal(sub.get("goodsAmount")));
        BigDecimal freight = nz(toBigDecimal(sub.get("freightAmount")));
        BigDecimal refunded = nz(toBigDecimal(sub.get("refundedAmount")));
        BigDecimal couponAmount = nz(toBigDecimal(sub.get("couponAmount")));
        BigDecimal commission = netCommissionBySub(subId);
        BigDecimal settleAmount = calcSettleAmount(goods, refunded, freight, couponAmount, commission);
        if (existing == null) {
            MerchantSettlement s = new MerchantSettlement();
            s.setSettlementNo(generateNo("ST"));
            s.setOrderId(toLong(sub.get("orderId")));
            s.setOrderNo(String.valueOf(sub.get("orderNo")));
            s.setSubOrderId(subId);
            s.setSubOrderNo(String.valueOf(sub.get("subOrderNo")));
            s.setShopId(toLong(sub.get("shopId")));
            s.setShopName(String.valueOf(sub.get("shopName")));
            s.setGoodsAmount(goods);
            s.setFreightAmount(freight);
            s.setRefundedAmount(refunded);
            s.setCommissionAmount(commission);
            s.setSettleAmount(settleAmount);
            s.setStatus("PENDING");
            s.setRemark(remark);
            mapper.insertSettlement(s);
            return mapper.findSettlementBySub(subId);
        }
        if ("PENDING".equals(existing.getStatus()) || "FROZEN".equals(existing.getStatus())) {
            boolean frozen = "FROZEN".equals(existing.getStatus());
            // 冻结中的结算单只刷新金额，状态与冻结原因保留，任何自动路径都不得推进为已结算
            mapper.updateSettlementAmounts(existing.getId(), goods, freight, refunded, commission, settleAmount,
                    frozen ? "FROZEN" : "PENDING",
                    frozen ? existing.getRemark() : (remark == null ? existing.getRemark() : remark));
        }
        return mapper.findSettlementBySub(subId);
    }

    /** 结算金额唯一口径：商品金额 - 已退款 + 运费 - 店铺优惠券分摊 - 佣金净额，最低 0 */
    private BigDecimal calcSettleAmount(BigDecimal goods, BigDecimal refunded, BigDecimal freight,
                                        BigDecimal couponAmount, BigDecimal commissionNet) {
        return nz(goods).subtract(nz(refunded)).add(nz(freight)).subtract(nz(couponAmount)).subtract(nz(commissionNet))
                .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal netCommissionBySub(Long subId) {
        BigDecimal v = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(commission_amount - refunded_commission_amount), 0)
                FROM order_commission WHERE sub_order_id = ?
                """, BigDecimal.class, subId);
        return nz(v);
    }

    @Transactional
    public Map<String, Object> settle(Long adminId, Long settlementId) {
        MerchantSettlement s = mapper.lockSettlement(settlementId);
        if (s == null) throw new BusinessException(404, "结算单不存在");
        if (!"PENDING".equals(s.getStatus())) {
            throw new BusinessException("冻结中的结算单不能直接结算，请先解冻；解冻后由系统按原规则继续结算");
        }
        throw new BusinessException("普通待结算单由系统自动结算，人工不再直接结算");
    }

    /** 财务手动冻结待结算单；冻结后不自动入账，商家不可提现该笔。 */
    @Transactional
    public Map<String, Object> freezeSettlement(Long adminId, Long settlementId, String reason) {
        String why = trim(reason);
        if (why == null || why.length() < 2 || why.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的冻结原因");
        }
        MerchantSettlement s = mapper.lockSettlement(settlementId);
        if (s == null) throw new BusinessException(404, "结算单不存在");
        if (!"PENDING".equals(s.getStatus())) {
            throw new BusinessException("仅待结算单可冻结，当前状态为「" + settlementStatusText(s.getStatus()) + "」");
        }
        int changed = jdbcTemplate.update("""
                UPDATE merchant_settlement SET status = 'FROZEN', remark = ?, updated_at = NOW()
                WHERE id = ? AND status = 'PENDING'
                """, "冻结原因：" + why, settlementId);
        if (changed != 1) throw new BusinessException(409, "结算单状态已变更，请刷新后重试");
        auditService.record("SETTLEMENT_FREEZE", "SETTLEMENT", settlementId,
                "settlementNo=" + s.getSettlementNo() + ", reason=" + why, WebUtils.currentIp());
        return findSettlementView(settlementId);
    }

    /** 解冻后无开放售后且订单已完成/虚拟已交付时立即继续结算，否则回到待结算等待后续完成。 */
    @Transactional
    public Map<String, Object> unfreezeSettlement(Long adminId, Long settlementId, String reason) {
        String why = trim(reason);
        if (why == null || why.length() < 2 || why.length() > 200) {
            throw new BusinessException("请填写 2~200 个字符的解冻原因");
        }
        MerchantSettlement s = mapper.lockSettlement(settlementId);
        if (s == null) throw new BusinessException(404, "结算单不存在");
        if (!"FROZEN".equals(s.getStatus())) {
            throw new BusinessException("仅冻结中的结算单可解冻，当前状态为「" + settlementStatusText(s.getStatus()) + "」");
        }
        if (hasOpenAftersale(s.getSubOrderId())) {
            throw new BusinessException("该结算单仍有进行中的售后纠纷，不能解冻");
        }
        int changed = jdbcTemplate.update("""
                UPDATE merchant_settlement SET status = 'PENDING', remark = ?, updated_at = NOW()
                WHERE id = ? AND status = 'FROZEN'
                """, "解冻原因：" + why, settlementId);
        if (changed != 1) throw new BusinessException(409, "结算单状态已变更，请刷新后重试");
        auditService.record("SETTLEMENT_UNFREEZE", "SETTLEMENT", settlementId,
                "settlementNo=" + s.getSettlementNo() + ", reason=" + why, WebUtils.currentIp());
        // 解冻后先按订单/退款现状重算；已全额退款则关闭，不再留下待结算残单
        MerchantSettlement refreshed = createOrRefreshSettlement(s.getSubOrderId(), "解冻后刷新结算金额：" + why);
        if (refreshed == null || !"PENDING".equals(refreshed.getStatus())) {
            return findSettlementView(settlementId);
        }
        String subStatus = jdbcTemplate.queryForObject("SELECT status FROM order_sub WHERE id = ?", String.class, s.getSubOrderId());
        boolean virtual = allVirtual(s.getSubOrderId());
        boolean canSettle = "COMPLETED".equals(subStatus)
                || (virtual && Set.of("PAID", "SHIPPED", "COMPLETED").contains(subStatus));
        if (canSettle && !hasOpenAftersale(s.getSubOrderId())) {
            settleInternal(settlementId, adminId, "管理员解冻后继续结算");
        }
        return findSettlementView(settlementId);
    }
    private void settleInternal(Long settlementId, Long operatorId, String settleRemark) {
        MerchantSettlement s = mapper.lockSettlement(settlementId);
        if (s == null) throw new BusinessException(404, "结算单不存在");
        if (!"PENDING".equals(s.getStatus())) {
            throw new BusinessException(409, "结算单当前状态为「" + settlementStatusText(s.getStatus()) + "」，不能结算");
        }
        if (mapper.markSettlementSettled(settlementId, operatorId, LocalDateTime.now()) != 1) {
            throw new BusinessException(409, "结算单状态已变更，请刷新重试");
        }
        BigDecimal amount = nz(s.getSettleAmount());
        Shop shop = shopMapper.findById(s.getShopId());
        String shopName = shop == null ? s.getShopName() : shop.getShopName();
        mapper.ensureAccount(s.getShopId(), shopName);
        MerchantAccount account = mapper.lockAccount(s.getShopId());
        BigDecimal available = nz(account.getAvailableBalance()).add(amount);
        BigDecimal frozen = nz(account.getFrozenBalance());
        BigDecimal totalIncome = nz(account.getTotalIncome()).add(amount);
        BigDecimal totalWithdrawn = nz(account.getTotalWithdrawn());
        mapper.updateAccount(account.getId(), available, frozen, totalIncome, totalWithdrawn);
        insertLedger(s.getShopId(), "SETTLEMENT_INCOME", amount, amount, ZERO, available, frozen,
                "SETTLEMENT", s.getId(), s.getSettlementNo(), operatorId == 0L ? "SYSTEM" : "PLATFORM", operatorId,
                (settleRemark == null ? "订单自动结算入账：" : settleRemark + "：") + s.getSubOrderNo());
        mapper.markCommissionStatusBySub(s.getSubOrderId(), "SETTLED");
    }

    private Map<String, Object> findSettlementView(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, settlement_no AS settlementNo, order_id AS orderId, order_no AS orderNo,
                       sub_order_id AS subOrderId, sub_order_no AS subOrderNo, shop_id AS shopId, shop_name AS shopName,
                       goods_amount AS goodsAmount, freight_amount AS freightAmount, refunded_amount AS refundedAmount,
                       commission_amount AS commissionAmount, settle_amount AS settleAmount, status,
                       settled_at AS settledAt, settled_by AS settledBy, remark, created_at AS createdAt, updated_at AS updatedAt
                FROM merchant_settlement WHERE id = ?
                """, id);
        if (rows.isEmpty()) throw new BusinessException(404, "结算单不存在");
        return rows.get(0);
    }

    // ==================================================================
    // 四、退款联动
    // ==================================================================

    @Transactional
    public void onOrderItemRefunded(Long subId, Long orderItemId, String operatorType, Long operatorId,
                                    Long afterSaleId, Long refundId) {
        OrderCommission oc = mapper.findCommissionByItem(orderItemId);
        if (oc == null) return;
        List<Map<String, Object>> items = jdbcTemplate.queryForList(
                "SELECT total_amount AS totalAmount, coupon_amount AS couponAmount, refunded_amount AS refundedAmount FROM order_item WHERE id = ?", orderItemId);
        if (items.isEmpty()) return;
        BigDecimal total = nz(toBigDecimal(items.get(0).get("totalAmount")));
        BigDecimal coupon = nz(toBigDecimal(items.get(0).get("couponAmount")));
        BigDecimal actualBase = total.subtract(coupon).max(BigDecimal.ZERO);
        BigDecimal refundedBase = nz(toBigDecimal(items.get(0).get("refundedAmount")));
        if (refundedBase.compareTo(actualBase) > 0) refundedBase = actualBase;
        BigDecimal rate = oc.getRate() == null ? BigDecimal.ZERO : oc.getRate();
        BigDecimal retained = actualBase.subtract(refundedBase).max(BigDecimal.ZERO);
        BigDecimal newCommission = retained.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal original = nz(oc.getCommissionAmount());
        BigDecimal refundedCommission = original.subtract(newCommission).max(BigDecimal.ZERO);
        boolean fullyRefunded = refundedBase.compareTo(actualBase) >= 0;
        MerchantSettlement settlement = mapper.findSettlementBySub(subId);
        String newStatus = fullyRefunded ? "WAIVED"
                : (settlement != null && "SETTLED".equals(settlement.getStatus()) ? "SETTLED" : "PENDING");
        mapper.updateCommissionRefund(oc.getId(), refundedBase, refundedCommission, newStatus);

        if (settlement == null || "CANCELLED".equals(settlement.getStatus())) return;
        MerchantSettlement locked = mapper.lockSettlement(settlement.getId());
        List<Map<String, Object>> subs = jdbcTemplate.queryForList("""
                SELECT status, goods_amount AS goodsAmount, freight_amount AS freightAmount,
                       refunded_amount AS refundedAmount, coupon_amount AS couponAmount
                FROM order_sub WHERE id = ?
                """, subId);
        if (subs.isEmpty()) return;
        Map<String, Object> sub = subs.get(0);
        String subStatus = String.valueOf(sub.get("status"));
        BigDecimal goods = nz(toBigDecimal(sub.get("goodsAmount")));
        BigDecimal freight = nz(toBigDecimal(sub.get("freightAmount")));
        BigDecimal refunded = nz(toBigDecimal(sub.get("refundedAmount")));
        BigDecimal couponAmount = nz(toBigDecimal(sub.get("couponAmount")));
        BigDecimal commissionNet = netCommissionBySub(subId);
        boolean cancel = "REFUNDED".equals(subStatus);
        BigDecimal newSettle = cancel ? ZERO : calcSettleAmount(goods, refunded, freight, couponAmount, commissionNet);
        BigDecimal oldSettle = nz(locked.getSettleAmount());

        if ("PENDING".equals(locked.getStatus()) || "FROZEN".equals(locked.getStatus())) {
            mapper.updateSettlementAmounts(locked.getId(), goods, freight, refunded, commissionNet, newSettle,
                    cancel ? "CANCELLED" : "PENDING",
                    cancel ? "子订单全部退款，结算单关闭" : locked.getRemark());
        } else if ("SETTLED".equals(locked.getStatus())) {
            BigDecimal delta = newSettle.subtract(oldSettle);
            if (delta.compareTo(BigDecimal.ZERO) != 0) {
                mapper.updateSettlementAmounts(locked.getId(), goods, freight, refunded, commissionNet, newSettle,
                        "SETTLED", (locked.getRemark() == null ? "" : locked.getRemark() + "；") + "售后退款调整结算金额");
                adjustAccountForRefund(locked.getShopId(), delta, locked.getId(), locked.getSettlementNo(),
                        operatorType, operatorId, afterSaleId, refundId);
            }
        }
    }

    private void adjustAccountForRefund(Long shopId, BigDecimal delta, Long settlementId, String settlementNo,
                                        String operatorType, Long operatorId, Long afterSaleId, Long refundId) {
        Shop shop = shopMapper.findById(shopId);
        mapper.ensureAccount(shopId, shop == null ? "" : shop.getShopName());
        MerchantAccount account = mapper.lockAccount(shopId);
        BigDecimal available = nz(account.getAvailableBalance()).add(delta);
        BigDecimal frozen = nz(account.getFrozenBalance());
        BigDecimal totalIncome = nz(account.getTotalIncome()).add(delta);
        BigDecimal totalWithdrawn = nz(account.getTotalWithdrawn());
        mapper.updateAccount(account.getId(), available, frozen, totalIncome, totalWithdrawn);
        insertLedger(shopId, "REFUND_ADJUSTMENT", delta.abs(), delta, ZERO, available, frozen,
                "AFTERSALE", refundId == null ? afterSaleId : refundId, settlementNo,
                operatorType == null ? "SYSTEM" : operatorType, operatorId,
                "售后退款扣减已结算金额（结算单 #" + settlementId + "）");
    }

    // ==================================================================
    // 五、提现
    // ==================================================================

    @Transactional
    public Map<String, Object> applyWithdrawal(Long userId, Long shopId, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:operate");
        Shop shop = shopAccess.requireShop(shopId);
        if (body == null) throw new BusinessException("参数不能为空");
        BigDecimal amount;
        try {
            amount = new BigDecimal(String.valueOf(body.get("amount")).trim()).setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) {
            throw new BusinessException("提现金额格式不正确");
        }
        if (amount.compareTo(new BigDecimal("0.01")) < 0) throw new BusinessException("提现金额必须大于 0");
        if (amount.compareTo(new BigDecimal("1000000")) > 0) throw new BusinessException("单次提现金额不能超过 1,000,000 元");
        String accountName = trim(body.get("accountName"));
        String bankName = trim(body.get("bankName"));
        String accountNo = trim(body.get("accountNo"));
        String remark = trim(body.get("remark"));
        if (accountName == null || accountName.length() < 2 || accountName.length() > 60) {
            throw new BusinessException("请填写 2~60 个字符的收款户名");
        }
        if (bankName == null || bankName.length() < 2 || bankName.length() > 100) {
            throw new BusinessException("请填写 2~100 个字符的开户行");
        }
        if (accountNo == null || accountNo.length() < 4 || accountNo.length() > 60) {
            throw new BusinessException("请填写 4~60 个字符的收款账号");
        }
        if (remark != null && remark.length() > 200) throw new BusinessException("备注不能超过 200 个字符");

        mapper.ensureAccount(shopId, shop.getShopName());
        MerchantAccount account = mapper.lockAccount(shopId);
        BigDecimal available = nz(account.getAvailableBalance());
        if (available.compareTo(amount) < 0) {
            throw new BusinessException("可用余额不足，当前可提现 ¥" + available.toPlainString());
        }
        BigDecimal frozen = nz(account.getFrozenBalance()).add(amount);
        BigDecimal newAvailable = available.subtract(amount);
        mapper.updateAccount(account.getId(), newAvailable, frozen, nz(account.getTotalIncome()), nz(account.getTotalWithdrawn()));

        boolean hasDefault = account.getPayoutAccountNo() != null && !account.getPayoutAccountNo().isBlank();
        boolean sameAsDefault = hasDefault
                && accountName.equals(account.getPayoutAccountName())
                && bankName.equals(account.getPayoutBankName())
                && accountNo.equals(account.getPayoutAccountNo());
        int oldShopDays = platformConfigService.getInt(PlatformConfigService.FINANCE_WITHDRAWAL_OLD_SHOP_DAYS, 30);
        BigDecimal autoApproveLimit = platformConfigService.getDecimal(PlatformConfigService.FINANCE_WITHDRAWAL_AUTO_APPROVE_LIMIT, "500");
        boolean oldShop = shop.getCreatedAt() != null
                && shop.getCreatedAt().isBefore(LocalDateTime.now().minusDays(oldShopDays));
        boolean autoApprove = sameAsDefault && oldShop && amount.compareTo(autoApproveLimit) <= 0;
        String riskReason = null;
        if (!hasDefault) {
            // 首次提现不落默认账户，必须审核+打款完成后才生效，防冒用
            riskReason = "首次提现，需人工核对收款账户";
        } else if (!sameAsDefault) {
            riskReason = "收款账户与默认账户不一致，需人工复核";
        } else if (!oldShop) {
            riskReason = "开店未满 " + oldShopDays + " 天，提现需人工审核";
        } else if (amount.compareTo(autoApproveLimit) > 0) {
            riskReason = "单笔超过 " + autoApproveLimit.stripTrailingZeros().toPlainString() + " 元，需人工审核";
        }

        WithdrawalRequest w = new WithdrawalRequest();
        w.setWithdrawalNo(generateNo("WD"));
        w.setShopId(shopId);
        w.setShopName(shop.getShopName());
        w.setAmount(amount);
        w.setAccountName(accountName);
        w.setBankName(bankName);
        w.setAccountNo(accountNo);
        w.setStatus(autoApprove ? "PAYABLE" : "PENDING");
        w.setAppliedBy(userId);
        w.setRemark(remark);
        w.setAutoApproved(autoApprove);
        w.setRiskReason(riskReason);
        mapper.insertWithdrawal(w);
        insertLedger(shopId, "WITHDRAW_FREEZE", amount, amount.negate(), amount, newAvailable, frozen,
                "WITHDRAWAL", w.getId(), w.getWithdrawalNo(), "MERCHANT", userId,
                autoApprove ? "系统自动通过，进入打款队列" : "提现申请冻结金额，等待人工审核");
        return findWithdrawalView(w.getId());
    }

    /** 商家自动提现与默认收款账户设置 */
    public Map<String, Object> payoutSettings(Long userId, Long shopId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:operate");
        Shop shop = shopAccess.requireShop(shopId);
        mapper.ensureAccount(shopId, shop.getShopName());
        Map<String, Object> m = jdbcTemplate.queryForMap("""
                SELECT auto_withdraw_enabled AS autoWithdrawEnabled, auto_withdraw_threshold AS autoWithdrawThreshold,
                       payout_account_name AS payoutAccountName, payout_bank_name AS payoutBankName,
                       payout_account_no AS payoutAccountNo, available_balance AS availableBalance
                FROM merchant_account WHERE shop_id = ?
                """, shopId);
        m.put("minThreshold", 100);
        return m;
    }

    @Transactional
    public Map<String, Object> savePayoutSettings(Long userId, Long shopId, Map<String, Object> body) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:operate");
        Shop shop = shopAccess.requireShop(shopId);
        if (body == null) throw new BusinessException("参数不能为空");
        mapper.ensureAccount(shopId, shop.getShopName());
        boolean enabled = Boolean.parseBoolean(String.valueOf(body.get("autoWithdrawEnabled")));
        BigDecimal threshold = null;
        if (body.get("autoWithdrawThreshold") != null && !String.valueOf(body.get("autoWithdrawThreshold")).isBlank()) {
            try {
                threshold = new BigDecimal(String.valueOf(body.get("autoWithdrawThreshold")).trim())
                        .setScale(2, RoundingMode.HALF_UP);
            } catch (Exception e) {
                throw new BusinessException("自动提现门槛格式不正确");
            }
            BigDecimal autoMin = platformConfigService.getDecimal(PlatformConfigService.FINANCE_AUTO_WITHDRAW_MIN, "100");
            if (enabled && (threshold.compareTo(autoMin) < 0
                    || threshold.compareTo(new BigDecimal("1000000")) > 0)) {
                throw new BusinessException("自动提现门槛需在 " + autoMin.stripTrailingZeros().toPlainString() + " ~ 1,000,000 元之间");
            }
        }
        String accountName = trim(body.get("payoutAccountName"));
        String bankName = trim(body.get("payoutBankName"));
        String accountNo = trim(body.get("payoutAccountNo"));
        if (accountNo != null) {
            if (accountName == null || accountName.length() < 2 || accountName.length() > 60) {
                throw new BusinessException("请填写 2~60 个字符的收款户名");
            }
            if (bankName == null || bankName.length() < 2 || bankName.length() > 100) {
                throw new BusinessException("请填写 2~100 个字符的开户行");
            }
            if (accountNo.length() < 4 || accountNo.length() > 60) {
                throw new BusinessException("请填写 4~60 个字符的收款账号");
            }
            Map<String, Object> cur = jdbcTemplate.queryForMap(
                    "SELECT payout_account_no AS payoutAccountNo FROM merchant_account WHERE shop_id = ?", shopId);
            Object existingNo = cur.get("payoutAccountNo");
            if (existingNo != null && !String.valueOf(existingNo).isBlank()
                    && !accountNo.equals(String.valueOf(existingNo))) {
                throw new BusinessException("默认收款账户已锁定，变更需联系平台人工核对，不能直接修改");
            }
            jdbcTemplate.update("""
                    UPDATE merchant_account SET payout_account_name = ?, payout_bank_name = ?, payout_account_no = ?
                    WHERE shop_id = ? AND (payout_account_no IS NULL OR payout_account_no = '')
                    """, accountName, bankName, accountNo, shopId);
        }
        jdbcTemplate.update("""
                UPDATE merchant_account SET auto_withdraw_enabled = ?, auto_withdraw_threshold = ?
                WHERE shop_id = ?
                """, enabled ? 1 : 0, threshold, shopId);
        return payoutSettings(userId, shopId);
    }

    /**
     * 平台人工核对后改默认收款账户。商家端只能在提现申请里提交换账户，不能直接改默认。
     */
    @Transactional
    public Map<String, Object> adminUpdatePayoutAccount(Long adminId, Long shopId, Map<String, Object> body) {
        if (shopMapper.findById(shopId) == null) throw new BusinessException(404, "店铺不存在");
        MerchantAccount account = mapper.lockAccount(shopId);
        if (account == null) throw new BusinessException(409, "商家账户不存在");
        String name = body == null || body.get("accountName") == null ? "" : String.valueOf(body.get("accountName")).trim();
        String bank = body == null || body.get("bankName") == null ? "" : String.valueOf(body.get("bankName")).trim();
        String no = body == null || body.get("accountNo") == null ? "" : String.valueOf(body.get("accountNo")).trim().replace(" ", "");
        if (name.length() < 2 || name.length() > 60) throw new BusinessException("收款人姓名需 2~60 个字符");
        if (bank.length() < 2 || bank.length() > 100) throw new BusinessException("开户行需 2~100 个字符");
        if (no.length() < 4 || no.length() > 60) throw new BusinessException("收款账号需 4~60 个字符");
        String before = String.valueOf(account.getPayoutAccountName()) + "/" + account.getPayoutBankName() + "/" + maskAccountNo(account.getPayoutAccountNo());
        jdbcTemplate.update("""
                UPDATE merchant_account SET payout_account_name = ?, payout_bank_name = ?, payout_account_no = ?
                WHERE id = ?
                """, name, bank, no, account.getId());
        jdbcTemplate.update("""
                INSERT INTO audit_log(operator_id, action, target_type, target_id, detail)
                VALUES(?, 'PAYOUT_ACCOUNT_UPDATE', 'SHOP', ?, ?)
                """, adminId, String.valueOf(shopId), "人工核对后修改默认收款账户：" + before + " -> " + name + "/" + bank + "/" + maskAccountNo(no));
        return adminAccountSummary(shopId);
    }

    private String maskAccountNo(String no) {
        if (no == null || no.isBlank()) return "";
        String v = no.trim();
        return v.length() <= 4 ? "****" : "****" + v.substring(v.length() - 4);
    }

    /**
     * 平台人工核对提现单收款账户：同步修正待打款单据与默认收款账户，避免只改默认账户但打款仍走旧账号。
     */
    @Transactional
    public Map<String, Object> adminUpdateWithdrawalAccount(Long adminId, Long id, Map<String, Object> body) {
        WithdrawalRequest w = mapper.lockWithdrawal(id);
        if (w == null) throw new BusinessException(404, "提现申请不存在");
        if (!"PENDING".equals(w.getStatus()) && !"PAYABLE".equals(w.getStatus())) {
            throw new BusinessException("只有待审核或待打款的提现单可以核对收款账户");
        }
        String name = body == null || body.get("accountName") == null ? "" : String.valueOf(body.get("accountName")).trim();
        String bank = body == null || body.get("bankName") == null ? "" : String.valueOf(body.get("bankName")).trim();
        String no = body == null || body.get("accountNo") == null ? "" : String.valueOf(body.get("accountNo")).trim().replace(" ", "");
        if (name.length() < 2 || name.length() > 60) throw new BusinessException("收款人姓名需 2~60 个字符");
        if (bank.length() < 2 || bank.length() > 100) throw new BusinessException("开户行需 2~100 个字符");
        if (no.length() < 4 || no.length() > 60) throw new BusinessException("收款账号需 4~60 个字符");
        String before = String.valueOf(w.getAccountName()) + "/" + w.getBankName() + "/" + maskAccountNo(w.getAccountNo());
        jdbcTemplate.update("""
                UPDATE withdrawal_request SET account_name = ?, bank_name = ?, account_no = ?
                WHERE id = ? AND status IN ('PENDING','PAYABLE')
                """, name, bank, no, id);
        MerchantAccount account = mapper.lockAccount(w.getShopId());
        if (account == null) throw new BusinessException(409, "商家账户不存在");
        jdbcTemplate.update("""
                UPDATE merchant_account SET payout_account_name = ?, payout_bank_name = ?, payout_account_no = ?
                WHERE id = ?
                """, name, bank, no, account.getId());
        jdbcTemplate.update("""
                INSERT INTO audit_log(operator_id, action, target_type, target_id, detail)
                VALUES(?, 'WITHDRAWAL_ACCOUNT_UPDATE', 'WITHDRAWAL', ?, ?)
                """, adminId, String.valueOf(id),
                "人工核对后修正提现收款账户：" + before + " -> " + name + "/" + bank + "/" + maskAccountNo(no));
        return findWithdrawalView(id);
    }
    /** 第一步：审核提现申请，只标记为待打款，不动资金、不标记已打款 */
    @Transactional
    public Map<String, Object> approveWithdrawal(Long adminId, Long id) {
        WithdrawalRequest w = mapper.lockWithdrawal(id);
        if (w == null) throw new BusinessException(404, "提现申请不存在");
        if (!"PENDING".equals(w.getStatus())) {
            if ("PAYABLE".equals(w.getStatus())) {
                throw new BusinessException("该提现已通过审核，请直接执行打款");
            }
            throw new BusinessException("该提现申请当前状态为「" + withdrawalStatusText(w.getStatus()) + "」，不可重复审核");
        }
        if (mapper.markWithdrawalReviewed(id, adminId, LocalDateTime.now()) != 1) {
            throw new BusinessException(409, "提现申请状态已变更，请刷新重试");
        }
        // 人工审核通过后才把本次收款账户落为默认账户；首笔提现与换账户都必须经过这一步
        MerchantAccount account = mapper.lockAccount(w.getShopId());
        if (account != null && !java.util.Objects.equals(account.getPayoutAccountNo(), w.getAccountNo())) {
            jdbcTemplate.update("""
                    UPDATE merchant_account SET payout_account_name = ?, payout_bank_name = ?, payout_account_no = ?
                    WHERE id = ?
                    """, w.getAccountName(), w.getBankName(), w.getAccountNo(), account.getId());
        }
        logWithdrawalAudit(adminId, id, "WITHDRAWAL_APPROVE",
                "提现审核通过，进入打款队列；收款账户经人工核对后设为默认");
        return findWithdrawalView(id);
    }

    /** 第二步：确认打款，必须填写打款凭证号，并校验冻结余额足够 */
    @Transactional
    public Map<String, Object> payWithdrawal(Long adminId, Long id, String voucher) {
        String v = voucher == null ? "" : voucher.trim();
        if (v.length() < 4 || v.length() > 120) {
            throw new BusinessException("请填写 4~120 个字符的打款凭证号/银行流水号");
        }
        WithdrawalRequest w = mapper.lockWithdrawal(id);
        if (w == null) throw new BusinessException(404, "提现申请不存在");
        if (!"PAYABLE".equals(w.getStatus())) {
            throw new BusinessException("该提现申请当前状态为「" + withdrawalStatusText(w.getStatus()) + "」，请先审核通过再打款");
        }
        MerchantAccount account = mapper.lockAccount(w.getShopId());
        if (account == null) throw new BusinessException(409, "商家账户不存在，无法完成打款");
        BigDecimal amount = nz(w.getAmount());
        BigDecimal frozen = nz(account.getFrozenBalance());
        if (frozen.compareTo(amount) < 0) {
            recordFinanceException("提现冻结余额不足", "提现单 " + w.getWithdrawalNo() + " 需打款 ¥"
                    + amount + "，但商家冻结余额仅 ¥" + frozen + "，已阻止打款，请人工核对账目。", "WITHDRAWAL", id, w.getShopId());
            throw new BusinessException(409, "冻结余额不足（冻结 ¥" + frozen + "，需打款 ¥" + amount + "），已挂异常待人工核对");
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.markWithdrawalPaid(id, adminId, v, now) != 1) {
            throw new BusinessException(409, "提现申请状态已变更，请刷新重试");
        }
        BigDecimal available = nz(account.getAvailableBalance());
        BigDecimal newFrozen = frozen.subtract(amount);
        BigDecimal totalWithdrawn = nz(account.getTotalWithdrawn()).add(amount);
        mapper.updateAccount(account.getId(), available, newFrozen, nz(account.getTotalIncome()), totalWithdrawn);
        insertLedger(w.getShopId(), "WITHDRAW_PAID", amount, ZERO, amount.negate(), available, newFrozen,
                "WITHDRAWAL", w.getId(), w.getWithdrawalNo(), "PLATFORM", adminId,
                "财务确认打款完成，凭证号：" + v);
        logWithdrawalAudit(adminId, id, "WITHDRAWAL_PAY", "打款凭证：" + v);
        return findWithdrawalView(id);
    }

    private void logWithdrawalAudit(Long adminId, Long id, String action, String detail) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO audit_log(operator_id, action, target_type, target_id, detail)
                    VALUES(?, ?, 'WITHDRAWAL', ?, ?)
                    """, adminId, action, String.valueOf(id), detail);
        } catch (Exception ignored) { }
    }

    private void recordFinanceException(String title, String detail, String targetType, Long targetId, Long shopId) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO risk_exception(type, level, title, detail, target_type, target_id, shop_id, status)
                    VALUES('FINANCE', 'HIGH', ?, ?, ?, ?, ?, 'OPEN')
                    """, title, detail, targetType, targetId, shopId);
        } catch (Exception ignored) { }
    }

    @Transactional
    public Map<String, Object> rejectWithdrawal(Long adminId, Long id, String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.length() < 2 || r.length() > 200) throw new BusinessException("请填写 2~200 个字符的驳回原因");
        WithdrawalRequest w = mapper.lockWithdrawal(id);
        if (w == null) throw new BusinessException(404, "提现申请不存在");
        if (!"PENDING".equals(w.getStatus()) && !"PAYABLE".equals(w.getStatus())) {
            throw new BusinessException("该提现申请当前状态为「" + withdrawalStatusText(w.getStatus()) + "」，不可重复审核");
        }
        LocalDateTime now = LocalDateTime.now();
        if (mapper.markWithdrawalRejected(id, adminId, r, now) != 1) {
            throw new BusinessException(409, "提现申请状态已变更，请刷新重试");
        }
        MerchantAccount account = mapper.lockAccount(w.getShopId());
        if (account == null) throw new BusinessException(409, "商家账户不存在，无法退回冻结金额");
        BigDecimal amount = nz(w.getAmount());
        BigDecimal frozenBefore = nz(account.getFrozenBalance());
        if (frozenBefore.compareTo(amount) < 0) {
            recordFinanceException("提现驳回冻结不足", "提现单 " + w.getWithdrawalNo() + " 驳回解冻 ¥"
                    + amount + "，但冻结余额仅 ¥" + frozenBefore + "，已阻止操作，请人工核对账目。",
                    "WITHDRAWAL", id, w.getShopId());
            throw new BusinessException(409, "冻结余额不足，无法驳回解冻，已挂异常待人工核对");
        }
        BigDecimal available = nz(account.getAvailableBalance()).add(amount);
        BigDecimal frozen = frozenBefore.subtract(amount);
        mapper.updateAccount(account.getId(), available, frozen, nz(account.getTotalIncome()), nz(account.getTotalWithdrawn()));
        insertLedger(w.getShopId(), "WITHDRAW_REJECT", amount, amount, amount.negate(), available, frozen,
                "WITHDRAWAL", w.getId(), w.getWithdrawalNo(), "PLATFORM", adminId, "提现驳回并解冻：" + r);
        return findWithdrawalView(id);
    }

    private Map<String, Object> findWithdrawalView(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, withdrawal_no AS withdrawalNo, shop_id AS shopId, shop_name AS shopName, amount,
                       account_name AS accountName, bank_name AS bankName, account_no AS accountNo,
                       status, reject_reason AS rejectReason, applied_by AS appliedBy,
                       reviewed_by AS reviewedBy, reviewed_at AS reviewedAt, remark,
                       auto_approved AS autoApproved, risk_reason AS riskReason,
                       paid_at AS paidAt, payout_voucher AS payoutVoucher,
                       created_at AS createdAt, updated_at AS updatedAt
                FROM withdrawal_request WHERE id = ?
                """, id);
        if (rows.isEmpty()) throw new BusinessException(404, "提现申请不存在");
        return rows.get(0);
    }

    // ==================================================================
    // 六、账户与流水查询
    // ==================================================================

    public Map<String, Object> accountSummary(Long userId, Long shopId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        return buildAccountSummary(shopId);
    }

    public Map<String, Object> adminAccountSummary(Long shopId) {
        return buildAccountSummary(shopId);
    }

    private Map<String, Object> buildAccountSummary(Long shopId) {
        Shop shop = shopMapper.findById(shopId);
        if (shop == null) throw new BusinessException(404, "店铺不存在");
        MerchantAccount a = mapper.findAccount(shopId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shopId", shopId);
        m.put("shopName", shop.getShopName());
        m.put("availableBalance", a == null ? ZERO : nz(a.getAvailableBalance()));
        m.put("frozenBalance", a == null ? ZERO : nz(a.getFrozenBalance()));
        m.put("totalIncome", a == null ? ZERO : nz(a.getTotalIncome()));
        m.put("totalWithdrawn", a == null ? ZERO : nz(a.getTotalWithdrawn()));
        BigDecimal totalBalance = nz(a == null ? ZERO : a.getAvailableBalance()).add(nz(a == null ? ZERO : a.getFrozenBalance()));
        m.put("totalBalance", totalBalance);
        BigDecimal pending = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(settle_amount), 0) FROM merchant_settlement WHERE shop_id = ? AND status IN ('PENDING','FROZEN')",
                BigDecimal.class, shopId);
        BigDecimal frozenSettlement = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(settle_amount), 0) FROM merchant_settlement WHERE shop_id = ? AND status = 'FROZEN'",
                BigDecimal.class, shopId);
        m.put("pendingSettlementAmount", nz(pending));
        m.put("frozenSettlementAmount", nz(frozenSettlement));
        return m;
    }

    public PageResult<Map<String, Object>> listCommissions(String status, String keyword, int page, int size) {
        return listCommissions(status, keyword, null, page, size);
    }

    public PageResult<Map<String, Object>> listCommissions(String status, String keyword, Long shopId, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        String st = normalizeFilter(status);
        if (st != null) { where.append(" AND oc.status = ? "); args.add(st); }
        if (shopId != null) { where.append(" AND oc.shop_id = ? "); args.add(shopId); }
        String kw = trim(keyword);
        if (kw != null) {
            where.append(" AND (om.order_no LIKE ? OR os.sub_order_no LIKE ? OR oi.spu_name LIKE ? OR s.shop_name LIKE ?) ");
            String like = "%" + kw + "%";
            args.addAll(List.of(like, like, like, like));
        }
        String from = """
                FROM order_commission oc
                JOIN order_main om ON om.id = oc.order_id
                JOIN order_sub os ON os.id = oc.sub_order_id
                JOIN order_item oi ON oi.id = oc.order_item_id
                LEFT JOIN shop s ON s.id = oc.shop_id
                """ + where;
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + from, Long.class, args.toArray());
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add((p - 1) * s);
        listArgs.add(s);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT oc.id, oc.order_id AS orderId, oc.sub_order_id AS subOrderId, oc.shop_id AS shopId,
                       s.shop_name AS shopName, om.order_no AS orderNo, os.sub_order_no AS subOrderNo,
                       oc.order_item_id AS orderItemId, oi.spu_name AS spuName, oc.rule_name AS ruleName,
                       oc.rate, oc.base_amount AS baseAmount, oc.commission_amount AS commissionAmount,
                       oc.refunded_base_amount AS refundedBaseAmount,
                       oc.refunded_commission_amount AS refundedCommissionAmount,
                       (oc.commission_amount - oc.refunded_commission_amount) AS netCommission,
                       oc.status, oc.created_at AS createdAt
                """ + from + " ORDER BY oc.id DESC LIMIT ?, ? ", listArgs.toArray());
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    public PageResult<Map<String, Object>> listSettlements(String status, Long shopId, String keyword, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        String st = normalizeFilter(status);
        if (st != null) { where.append(" AND ms.status = ? "); args.add(st); }
        if (shopId != null) { where.append(" AND ms.shop_id = ? "); args.add(shopId); }
        String kw = trim(keyword);
        if (kw != null) {
            where.append(" AND (ms.order_no LIKE ? OR ms.sub_order_no LIKE ? OR ms.shop_name LIKE ?) ");
            String like = "%" + kw + "%";
            args.addAll(List.of(like, like, like));
        }
        String from = " FROM merchant_settlement ms " + where;
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + from, Long.class, args.toArray());
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add((p - 1) * s);
        listArgs.add(s);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT ms.id, ms.settlement_no AS settlementNo, ms.order_id AS orderId, ms.order_no AS orderNo,
                       ms.sub_order_id AS subOrderId, ms.sub_order_no AS subOrderNo, ms.shop_id AS shopId,
                       ms.shop_name AS shopName, ms.goods_amount AS goodsAmount, ms.freight_amount AS freightAmount,
                       ms.refunded_amount AS refundedAmount, ms.commission_amount AS commissionAmount,
                       ms.settle_amount AS settleAmount, ms.status, ms.settled_at AS settledAt,
                       ms.settled_by AS settledBy, ms.remark, ms.created_at AS createdAt, ms.updated_at AS updatedAt
                """ + from + " ORDER BY ms.id DESC LIMIT ?, ? ", listArgs.toArray());
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    /** 已结算后退款的佣金/结算冲正复核：核对记录并留痕 */
    @Transactional
    public Map<String, Object> reviewSettlementReversal(Long adminId, Long settlementId, String note) {
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT id, settlement_no, status, refunded_amount FROM merchant_settlement WHERE id = ?", settlementId);
        if (!"SETTLED".equals(String.valueOf(row.get("status")))) {
            throw new BusinessException("只有已结算的退款记录需要做冲正复核");
        }
        if (new BigDecimal(String.valueOf(row.get("refunded_amount") == null ? "0" : row.get("refunded_amount")))
                .compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("该结算单没有退款冲正记录");
        }
        String mark = "[冲正复核] " + LocalDateTime.now().withNano(0) + " 管理员 " + adminId
                + " 已复核：" + (note == null || note.isBlank() ? "退款金额与佣金冲减一致" : note.trim());
        jdbcTemplate.update("UPDATE merchant_settlement SET remark = CONCAT(COALESCE(remark,''), ?), updated_at = NOW() WHERE id = ?",
                "；" + mark, settlementId);
        return jdbcTemplate.queryForMap("""
                SELECT id, settlement_no AS settlementNo, shop_name AS shopName, order_no AS orderNo,
                       sub_order_no AS subOrderNo, refunded_amount AS refundedAmount,
                       commission_amount AS commissionAmount, settle_amount AS settleAmount,
                       status, remark, settled_at AS settledAt
                FROM merchant_settlement WHERE id = ?
                """, settlementId);
    }

    public PageResult<Map<String, Object>> listWithdrawals(String status, Long shopId, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        String st = normalizeFilter(status);
        if (st != null) { where.append(" AND w.status = ? "); args.add(st); }
        if (shopId != null) { where.append(" AND w.shop_id = ? "); args.add(shopId); }
        String from = " FROM withdrawal_request w " + where;
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + from, Long.class, args.toArray());
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add((p - 1) * s);
        listArgs.add(s);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT w.id, w.withdrawal_no AS withdrawalNo, w.shop_id AS shopId, w.shop_name AS shopName,
                       w.amount, w.account_name AS accountName, w.bank_name AS bankName, w.account_no AS accountNo,
                       w.status, w.reject_reason AS rejectReason, w.applied_by AS appliedBy,
                       w.reviewed_by AS reviewedBy, w.reviewed_at AS reviewedAt, w.remark,
                       w.auto_approved AS autoApproved, w.risk_reason AS riskReason,
                       w.created_at AS createdAt, w.updated_at AS updatedAt
                """ + from + " ORDER BY w.id DESC LIMIT ?, ? ", listArgs.toArray());
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    public PageResult<Map<String, Object>> listLedger(Long shopId, String type, int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        if (shopId != null) { where.append(" AND fl.shop_id = ? "); args.add(shopId); }
        String tp = normalizeFilter(type);
        if (tp != null) { where.append(" AND fl.type = ? "); args.add(tp); }
        String from = " FROM fund_ledger fl " + where;
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + from, Long.class, args.toArray());
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add((p - 1) * s);
        listArgs.add(s);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT fl.id, fl.ledger_no AS ledgerNo, fl.shop_id AS shopId, s.shop_name AS shopName,
                       fl.type, fl.amount, fl.available_change AS availableChange, fl.frozen_change AS frozenChange,
                       fl.available_after AS availableAfter, fl.frozen_after AS frozenAfter,
                       fl.biz_type AS bizType, fl.biz_id AS bizId, fl.biz_no AS bizNo,
                       fl.operator_type AS operatorType, fl.operator_id AS operatorId,
                       fl.remark, fl.created_at AS createdAt
                FROM fund_ledger fl LEFT JOIN shop s ON s.id = fl.shop_id
                """ + where + " ORDER BY fl.id DESC LIMIT ?, ? ", listArgs.toArray());
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    // 商家端代理方法（统一做店铺权限校验）
    public PageResult<Map<String, Object>> shopCommissions(Long userId, Long shopId, String status, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        return listCommissions(status, null, shopId, page, size);
    }

    public PageResult<Map<String, Object>> shopSettlements(Long userId, Long shopId, String status, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        return listSettlements(status, shopId, null, page, size);
    }

    public PageResult<Map<String, Object>> shopWithdrawals(Long userId, Long shopId, String status, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        return listWithdrawals(status, shopId, page, size);
    }

    public PageResult<Map<String, Object>> shopLedger(Long userId, Long shopId, String type, int page, int size) {
        shopAccess.requireShopPermission(userId, shopId, "shop:finance:view");
        return listLedger(shopId, type, page, size);
    }

    // ==================================================================
    // 七、平台财务总览与对账
    // ==================================================================

    private boolean gmvIncludeFreight() {
        try {
            String v = jdbcTemplate.query(
                    "SELECT config_value FROM system_config WHERE config_key = 'finance.gmv_include_freight'",
                    rs -> rs.next() ? rs.getString(1) : null);
            return "true".equalsIgnoreCase(v) || "1".equals(v);
        } catch (Exception e) {
            return false;
        }
    }

    public Map<String, Object> overview() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pendingSettlementCount", queryLong("SELECT COUNT(*) FROM merchant_settlement WHERE status IN ('PENDING','FROZEN')"));
        m.put("pendingSettlementAmount", queryDecimal("SELECT COALESCE(SUM(settle_amount),0) FROM merchant_settlement WHERE status IN ('PENDING','FROZEN')"));
        m.put("frozenSettlementAmount", queryDecimal("SELECT COALESCE(SUM(settle_amount),0) FROM merchant_settlement WHERE status = 'FROZEN'"));
        m.put("pendingWithdrawalCount", queryLong("SELECT COUNT(*) FROM withdrawal_request WHERE status IN ('PENDING','PAYABLE')"));
        m.put("pendingWithdrawalAmount", queryDecimal("SELECT COALESCE(SUM(amount),0) FROM withdrawal_request WHERE status IN ('PENDING','PAYABLE')"));
        m.put("totalCommission", queryDecimal("SELECT COALESCE(SUM(commission_amount - refunded_commission_amount),0) FROM order_commission"));
        m.put("totalSettled", queryDecimal("SELECT COALESCE(SUM(settle_amount),0) FROM merchant_settlement WHERE status = 'SETTLED'"));
        m.put("totalWithdrawn", queryDecimal("SELECT COALESCE(SUM(amount),0) FROM withdrawal_request WHERE status = 'PAID'"));
        m.put("totalAvailableBalance", queryDecimal("SELECT COALESCE(SUM(available_balance),0) FROM merchant_account"));
        m.put("totalFrozenBalance", queryDecimal("SELECT COALESCE(SUM(frozen_balance),0) FROM merchant_account"));
        // GMV 唯一口径：默认不含运费，可经 system_config.finance.gmv_include_freight 切为含运费；净GMV再扣已退款
        boolean includeFreight = gmvIncludeFreight();
        String goodsExpr = includeFreight ? "paid_amount" : "GREATEST(paid_amount - freight_amount, 0)";
        String netExpr = includeFreight ? "GREATEST(paid_amount - refunded_amount, 0)"
                : "GREATEST(paid_amount - refunded_amount - freight_amount, 0)";
        m.put("gmvIncludeFreight", includeFreight);
        m.put("totalGmv", queryDecimal("SELECT COALESCE(SUM(" + goodsExpr + "),0) FROM order_main WHERE paid_at IS NOT NULL AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')"));
        m.put("netGmv", queryDecimal("SELECT COALESCE(SUM(" + netExpr + "),0) FROM order_main WHERE paid_at IS NOT NULL AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')"));
        m.put("todayGmv", queryDecimal("SELECT COALESCE(SUM(" + goodsExpr + "),0) FROM order_main WHERE paid_at >= CURDATE() AND paid_at < DATE_ADD(CURDATE(), INTERVAL 1 DAY) AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')"));
        m.put("todayOrders", queryLong("SELECT COUNT(*) FROM order_main WHERE paid_at >= CURDATE() AND paid_at < DATE_ADD(CURDATE(), INTERVAL 1 DAY) AND status IN ('PAID','SHIPPED','COMPLETED','REFUNDED')"));
        return m;
    }

    @Transactional
    public Map<String, Object> generateReconciliation(Long adminId, Map<String, Object> body) {
        LocalDate start;
        LocalDate end;
        try {
            start = LocalDate.parse(String.valueOf(body.get("startDate")).trim());
            end = LocalDate.parse(String.valueOf(body.get("endDate")).trim());
        } catch (Exception e) {
            throw new BusinessException("请填写正确的对账起止日期（yyyy-MM-dd）");
        }
        if (end.isBefore(start)) throw new BusinessException("结束日期不能早于开始日期");
        if (start.plusDays(366).isBefore(end)) throw new BusinessException("单次对账区间不能超过 366 天");
        LocalDateTime from = start.atStartOfDay();
        LocalDateTime toExclusive = end.plusDays(1).atStartOfDay();

        BigDecimal paid = queryDecimal("SELECT COALESCE(SUM(amount),0) FROM payment_record WHERE status = 'SUCCESS' AND paid_at >= ? AND paid_at < ?", from, toExclusive);
        BigDecimal refunded = queryDecimal("SELECT COALESCE(SUM(amount),0) FROM refund_record WHERE status = 'SUCCESS' AND created_at >= ? AND created_at < ?", from, toExclusive);
        BigDecimal settledInPeriod = queryDecimal("SELECT COALESCE(SUM(settle_amount),0) FROM merchant_settlement WHERE status = 'SETTLED' AND settled_at >= ? AND settled_at < ?", from, toExclusive);
        BigDecimal pendingSettlement = queryDecimal("SELECT COALESCE(SUM(settle_amount),0) FROM merchant_settlement WHERE status IN ('PENDING','FROZEN') AND created_at < ?", toExclusive);
        BigDecimal withdrawalAmount = queryDecimal("SELECT COALESCE(SUM(amount),0) FROM withdrawal_request WHERE status = 'PAID' AND reviewed_at >= ? AND reviewed_at < ?", from, toExclusive);

        List<Map<String, Object>> subs = jdbcTemplate.queryForList("""
                SELECT os.shop_id AS shopId, os.shop_name AS shopName, os.id AS subId, os.status,
                       os.goods_amount AS goodsAmount, os.freight_amount AS freightAmount,
                       os.refunded_amount AS refundedAmount, os.coupon_amount AS couponAmount,
                       (SELECT COALESCE(SUM(oc.commission_amount - oc.refunded_commission_amount), 0)
                          FROM order_commission oc WHERE oc.sub_order_id = os.id) AS commissionNet,
                       (SELECT COALESCE(SUM(CASE WHEN ms.status IN ('PENDING','SETTLED') THEN ms.settle_amount ELSE 0 END), 0)
                          FROM merchant_settlement ms WHERE ms.sub_order_id = os.id) AS settlementAmount,
                       (SELECT ms.status FROM merchant_settlement ms WHERE ms.sub_order_id = os.id LIMIT 1) AS settlementStatus
                FROM order_sub os JOIN order_main om ON om.id = os.order_id
                WHERE om.paid_at >= ? AND om.paid_at < ? AND om.status <> 'CANCELLED'
                """, from, toExclusive);

        BigDecimal commissionTotal = ZERO;
        BigDecimal settlementTotal = ZERO;
        BigDecimal unsettledTotal = ZERO;
        BigDecimal formulaDiff = ZERO;
        Map<Long, Map<String, Object>> byShop = new LinkedHashMap<>();
        for (Map<String, Object> row : subs) {
            Long shopId = toLong(row.get("shopId"));
            String shopName = String.valueOf(row.get("shopName"));
            String status = String.valueOf(row.get("status"));
            BigDecimal goods = nz(toBigDecimal(row.get("goodsAmount")));
            BigDecimal freight = nz(toBigDecimal(row.get("freightAmount")));
            BigDecimal refund = nz(toBigDecimal(row.get("refundedAmount")));
            BigDecimal couponAmount = nz(toBigDecimal(row.get("couponAmount")));
            BigDecimal comm = nz(toBigDecimal(row.get("commissionNet")));
            BigDecimal settlementAmt = nz(toBigDecimal(row.get("settlementAmount")));
            String settlementStatus = row.get("settlementStatus") == null ? null : String.valueOf(row.get("settlementStatus"));
            BigDecimal subNet = goods.subtract(refund).add(freight).subtract(couponAmount).max(BigDecimal.ZERO);
            commissionTotal = commissionTotal.add(comm);
            settlementTotal = settlementTotal.add(settlementAmt);
            BigDecimal expectedSettle = subNet.subtract(comm).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal subUnsettled = ZERO;
            BigDecimal subDiff = ZERO;
            if ("COMPLETED".equals(status) || settlementStatus != null) {
                subDiff = settlementAmt.subtract(expectedSettle);
            } else if ("PAID".equals(status) || "SHIPPED".equals(status)) {
                subUnsettled = expectedSettle;
                unsettledTotal = unsettledTotal.add(subUnsettled);
            } else if ("REFUNDED".equals(status)) {
                subDiff = settlementAmt;
            }
            formulaDiff = formulaDiff.add(subDiff);
            Map<String, Object> shopRow = byShop.computeIfAbsent(shopId, k -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("shopId", shopId);
                x.put("shopName", shopName);
                x.put("orderAmount", ZERO);
                x.put("commissionAmount", ZERO);
                x.put("settlementAmount", ZERO);
                x.put("unsettledAmount", ZERO);
                x.put("diff", ZERO);
                x.put("subCount", 0);
                return x;
            });
            shopRow.put("orderAmount", ((BigDecimal) shopRow.get("orderAmount")).add(subNet));
            shopRow.put("commissionAmount", ((BigDecimal) shopRow.get("commissionAmount")).add(comm));
            shopRow.put("settlementAmount", ((BigDecimal) shopRow.get("settlementAmount")).add(settlementAmt));
            shopRow.put("unsettledAmount", ((BigDecimal) shopRow.get("unsettledAmount")).add(subUnsettled));
            shopRow.put("diff", ((BigDecimal) shopRow.get("diff")).add(subDiff));
            shopRow.put("subCount", ((Integer) shopRow.get("subCount")) + 1);
        }

        BigDecimal orderNet = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(paid_amount - refunded_amount), 0) FROM order_main
                WHERE paid_at >= ? AND paid_at < ? AND status <> 'CANCELLED'
                """, BigDecimal.class, from, toExclusive);
        orderNet = nz(orderNet);
        BigDecimal formulaCheck = orderNet.subtract(commissionTotal.add(settlementTotal).add(unsettledTotal));
        BigDecimal checkDiff = formulaCheck.add(formulaDiff).setScale(2, RoundingMode.HALF_UP);
        BigDecimal netCollected = paid.subtract(refunded).setScale(2, RoundingMode.HALF_UP);

        FinanceReconciliation r = new FinanceReconciliation();
        r.setReconNo(generateNo("RC"));
        r.setPeriodStart(start);
        r.setPeriodEnd(end);
        r.setPaidAmount(paid.setScale(2, RoundingMode.HALF_UP));
        r.setRefundedAmount(refunded.setScale(2, RoundingMode.HALF_UP));
        r.setNetCollected(netCollected);
        r.setCommissionAmount(commissionTotal.setScale(2, RoundingMode.HALF_UP));
        r.setSettlementTotal(settlementTotal.setScale(2, RoundingMode.HALF_UP));
        r.setUnsettledAmount(unsettledTotal.setScale(2, RoundingMode.HALF_UP));
        r.setSettledAmount(settledInPeriod.setScale(2, RoundingMode.HALF_UP));
        r.setPendingSettlementAmount(pendingSettlement.setScale(2, RoundingMode.HALF_UP));
        r.setWithdrawalAmount(withdrawalAmount.setScale(2, RoundingMode.HALF_UP));
        r.setCheckDiff(checkDiff);
        r.setStatus(checkDiff.abs().compareTo(new BigDecimal("0.01")) < 0 ? "BALANCED" : "DIFF");
        try {
            r.setDetailJson(objectMapper.writeValueAsString(new ArrayList<>(byShop.values())));
        } catch (Exception e) {
            r.setDetailJson("[]");
        }
        r.setCreatedBy(adminId);
        mapper.insertReconciliation(r);
        return findReconciliation(r.getId());
    }

    public PageResult<Map<String, Object>> listReconciliations(int page, int size) {
        int p = Math.max(page, 1), s = Math.min(Math.max(size, 1), 100);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM finance_reconciliation", Long.class);
        List<Map<String, Object>> list = jdbcTemplate.queryForList("""
                SELECT id, recon_no AS reconNo, DATE_FORMAT(period_start, '%Y-%m-%d') AS periodStart,
                       DATE_FORMAT(period_end, '%Y-%m-%d') AS periodEnd,
                       paid_amount AS paidAmount, refunded_amount AS refundedAmount, net_collected AS netCollected,
                       commission_amount AS commissionAmount, settlement_total AS settlementTotal,
                       unsettled_amount AS unsettledAmount, settled_amount AS settledAmount,
                       pending_settlement_amount AS pendingSettlementAmount, withdrawal_amount AS withdrawalAmount,
                       check_diff AS checkDiff, status, created_by AS createdBy, created_at AS createdAt
                FROM finance_reconciliation ORDER BY id DESC LIMIT ?, ?
                """, (p - 1) * s, s);
        return new PageResult<>(list, total == null ? 0 : total, p, s);
    }

    public Map<String, Object> findReconciliation(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, recon_no AS reconNo, DATE_FORMAT(period_start, '%Y-%m-%d') AS periodStart,
                       DATE_FORMAT(period_end, '%Y-%m-%d') AS periodEnd,
                       paid_amount AS paidAmount, refunded_amount AS refundedAmount, net_collected AS netCollected,
                       commission_amount AS commissionAmount, settlement_total AS settlementTotal,
                       unsettled_amount AS unsettledAmount, settled_amount AS settledAmount,
                       pending_settlement_amount AS pendingSettlementAmount, withdrawal_amount AS withdrawalAmount,
                       check_diff AS checkDiff, status, detail_json AS detailJson, created_by AS createdBy,
                       created_at AS createdAt
                FROM finance_reconciliation WHERE id = ?
                """, id);
        if (rows.isEmpty()) throw new BusinessException(404, "对账记录不存在");
        Map<String, Object> m = new LinkedHashMap<>(rows.get(0));
        String detail = (String) m.remove("detailJson");
        try {
            m.put("detail", detail == null ? List.of() : objectMapper.readValue(detail, List.class));
        } catch (Exception e) {
            m.put("detail", List.of());
        }
        return m;
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private void insertLedger(Long shopId, String type, BigDecimal amount, BigDecimal availableChange,
                              BigDecimal frozenChange, BigDecimal availableAfter, BigDecimal frozenAfter,
                              String bizType, Long bizId, String bizNo, String operatorType, Long operatorId,
                              String remark) {
        FundLedger l = new FundLedger();
        l.setLedgerNo(generateNo("FL"));
        l.setShopId(shopId);
        l.setType(type);
        l.setAmount(nz(amount).abs());
        l.setAvailableChange(nz(availableChange));
        l.setFrozenChange(nz(frozenChange));
        l.setAvailableAfter(nz(availableAfter));
        l.setFrozenAfter(nz(frozenAfter));
        l.setBizType(bizType);
        l.setBizId(bizId);
        l.setBizNo(bizNo);
        l.setOperatorType(operatorType == null ? "SYSTEM" : operatorType);
        l.setOperatorId(operatorId);
        l.setRemark(remark != null && remark.length() > 250 ? remark.substring(0, 250) : remark);
        mapper.insertLedger(l);
    }

    private String generateNo(String prefix) {
        for (int i = 0; i < 5; i++) {
            String no = prefix + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
            boolean exists = switch (prefix) {
                case "ST" -> jdbcTemplate.queryForObject("SELECT COUNT(*) FROM merchant_settlement WHERE settlement_no = ?", Integer.class, no) > 0;
                case "WD" -> jdbcTemplate.queryForObject("SELECT COUNT(*) FROM withdrawal_request WHERE withdrawal_no = ?", Integer.class, no) > 0;
                case "FL" -> jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fund_ledger WHERE ledger_no = ?", Integer.class, no) > 0;
                case "RC" -> jdbcTemplate.queryForObject("SELECT COUNT(*) FROM finance_reconciliation WHERE recon_no = ?", Integer.class, no) > 0;
                default -> false;
            };
            if (!exists) return no;
        }
        throw new BusinessException(500, "单号生成失败，请重试");
    }

    private long queryLong(String sql, Object... args) {
        Long v = jdbcTemplate.queryForObject(sql, Long.class, args);
        return v == null ? 0L : v;
    }

    private BigDecimal queryDecimal(String sql, Object... args) {
        BigDecimal v = jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
        return nz(v);
    }

    private BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO : v.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal toBigDecimal(Object v) {
        if (v == null) return null;
        if (v instanceof BigDecimal bd) return bd;
        return new BigDecimal(v.toString());
    }

    private Long toLong(Object v) {
        return v == null ? null : ((Number) v).longValue();
    }

    private String trim(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private Long parseLong(Object v) {
        if (v == null || v.toString().isBlank()) return null;
        try { return Long.valueOf(v.toString().trim()); } catch (Exception e) { throw new BusinessException("ID 格式不正确"); }
    }

    private Integer parseInt(Object v) {
        if (v == null || v.toString().isBlank()) return null;
        try { return Integer.valueOf(v.toString().trim()); } catch (Exception e) { throw new BusinessException("优先级格式不正确"); }
    }

    private String normalizeFilter(String s) {
        if (s == null) return null;
        String v = s.trim().toUpperCase();
        return v.isEmpty() || "ALL".equals(v) ? null : v;
    }

    public static String settlementStatusText(String s) {
        if (s == null) return "";
        return switch (s) {
            case "PENDING" -> "待结算";
            case "SETTLED" -> "已结算";
            case "CANCELLED" -> "已取消";
            case "FROZEN" -> "冻结中";
            default -> s;
        };
    }

    public static String withdrawalStatusText(String s) {
        if (s == null) return "";
        return switch (s) {
            case "PENDING" -> "待审核";
            case "PAYABLE" -> "待打款（自动通过）";
            case "PAID" -> "已打款";
            case "REJECTED" -> "已驳回";
            default -> s;
        };
    }
}