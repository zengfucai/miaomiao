package com.miaomiao.inventory.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.inventory.entity.InventoryFlow;
import com.miaomiao.inventory.entity.InventoryReservation;
import com.miaomiao.inventory.entity.SkuInventory;
import com.miaomiao.inventory.mapper.InventoryMapper;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 库存服务：四类数量（available/reserved/sold/frozen）+ 只增不改的流水 + 幂等预占单。
 * 防超卖依赖数据库条件 UPDATE（available >= qty），不做“先查后改”。
 */
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryMapper inventoryMapper;
    private final ProductMapper productMapper;

    // ------------------------------------------------------------------
    // 初始化 / 查询
    // ------------------------------------------------------------------

    @Transactional
    public void initStock(Long skuId, int initialAvailable) {
        if (initialAvailable < 0) {
            throw new BusinessException("初始库存不能为负");
        }
        SkuInventory inv = new SkuInventory();
        inv.setSkuId(skuId);
        inv.setAvailable(initialAvailable);
        inventoryMapper.insertInventory(inv);
        recordFlow(skuId, "INBOUND", initialAvailable, 0, 0, 0, "ADJUST", null, "初始化库存", null);
    }

    public SkuInventory getInventory(Long skuId) {
        SkuInventory inv = inventoryMapper.findBySkuId(skuId);
        if (inv == null) {
            throw new BusinessException("库存记录不存在");
        }
        return inv;
    }

    public List<InventoryFlow> listFlows(Long skuId, String type, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return inventoryMapper.findFlows(skuId, type, (safePage - 1) * safeSize, safeSize);
    }

    // ------------------------------------------------------------------
    // 商家库存调整
    // ------------------------------------------------------------------

    @Transactional
    public SkuInventory adjustStock(Long skuId, String changeType, int quantity, String remark, Long operatorId) {
        ProductSku sku = productMapper.findSkuById(skuId);
        if (sku == null) {
            throw new BusinessException("SKU 不存在");
        }
        if (quantity == 0) {
            throw new BusinessException("调整数量不能为 0");
        }
        SkuInventory before = requireInventory(skuId);
        String type = changeType == null ? "" : changeType.toUpperCase();
        int delta;
        switch (type) {
            case "INBOUND" -> {
                if (quantity <= 0) {
                    throw new BusinessException("入库数量必须大于 0");
                }
                delta = quantity;
                inventoryMapper.addAvailable(skuId, delta);
                recordFlow(skuId, "INBOUND", delta, 0, 0, 0, "ADJUST", null, remark, operatorId);
            }
            case "OUTBOUND" -> {
                if (quantity <= 0) {
                    throw new BusinessException("出库数量必须大于 0");
                }
                delta = -quantity;
                if (inventoryMapper.deductAvailable(skuId, quantity) == 0) {
                    throw new BusinessException(409, "可售库存不足，当前可售 " + before.getAvailable());
                }
                recordFlow(skuId, "ADJUST", -quantity, 0, 0, 0, "ADJUST", null, remark, operatorId);
            }
            case "ADJUST" -> {
                delta = quantity;
                if (delta > 0) {
                    inventoryMapper.addAvailable(skuId, delta);
                } else if (inventoryMapper.deductAvailable(skuId, -delta) == 0) {
                    throw new BusinessException(409, "可售库存不足，当前可售 " + before.getAvailable());
                }
                recordFlow(skuId, "ADJUST", delta, 0, 0, 0, "ADJUST", null, remark, operatorId);
            }
            default -> throw new BusinessException("库存变动类型只能为 INBOUND / OUTBOUND / ADJUST");
        }
        return requireInventory(skuId);
    }

    private SkuInventory requireInventory(Long skuId) {
        SkuInventory inv = inventoryMapper.findBySkuId(skuId);
        if (inv == null) {
            throw new BusinessException("库存记录不存在");
        }
        return inv;
    }

    /** 校验并返回 SKU 对应的商品（供商家接口鉴权使用） */
    public ProductSpu requireSpuOfSku(Long skuId) {
        ProductSku sku = productMapper.findSkuById(skuId);
        if (sku == null) {
            throw new BusinessException("SKU 不存在");
        }
        return productMapper.findSpuById(sku.getSpuId());
    }

    // ------------------------------------------------------------------
    // 预占 / 确认 / 释放（按 sku_id + ref_type + ref_id 幂等）
    // ------------------------------------------------------------------

    @Transactional
    public InventoryReservation reserve(Long skuId, int quantity, String refType, Long refId, LocalDateTime expireAt) {
        if (quantity <= 0) {
            throw new BusinessException("预占数量必须大于 0");
        }
        if (refId == null) {
            throw new BusinessException("预占业务单号不能为空");
        }
        String type = refType == null || refType.isBlank() ? "ORDER" : refType;
        InventoryReservation existing = inventoryMapper.findReservation(skuId, type, refId);
        if (existing != null) {
            if ("RELEASED".equals(existing.getStatus())) {
                throw new BusinessException(409, "该单据的库存预占已释放，不能重复使用同一单据号");
            }
            return existing;
        }
        // 先占位（唯一键保证同一单据只能有一条预占），再条件扣减可售库存
        InventoryReservation reservation = new InventoryReservation();
        reservation.setSkuId(skuId);
        reservation.setQuantity(quantity);
        reservation.setRefType(type);
        reservation.setRefId(refId);
        reservation.setStatus("RESERVED");
        reservation.setExpireAt(expireAt);
        inventoryMapper.insertReservation(reservation);

        if (inventoryMapper.reserve(skuId, quantity) == 0) {
            SkuInventory inv = inventoryMapper.findBySkuId(skuId);
            int available = inv == null ? 0 : inv.getAvailable();
            throw new BusinessException(409, "库存不足，当前可售 " + available);
        }
        recordFlow(skuId, "RESERVE", -quantity, quantity, 0, 0, type, refId, "下单预占", null);
        return reservation;
    }

    /** 按业务单据批量预占（用于订单多 SKU） */
    @Transactional
    public void reserveAll(List<Long> skuIds, List<Integer> quantities, String refType, Long refId, LocalDateTime expireAt) {
        for (int i = 0; i < skuIds.size(); i++) {
            reserve(skuIds.get(i), quantities.get(i), refType, refId, expireAt);
        }
    }

    @Transactional
    public void confirm(Long reservationId) {
        InventoryReservation r = inventoryMapper.findReservationById(reservationId);
        if (r == null) {
            throw new BusinessException("预占记录不存在");
        }
        if ("CONFIRMED".equals(r.getStatus())) {
            return; // 幂等
        }
        if (!"RESERVED".equals(r.getStatus())) {
            throw new BusinessException("预占记录已释放，无法确认");
        }
        if (inventoryMapper.casReservationStatus(reservationId, "RESERVED", "CONFIRMED") == 0) {
            // 并发下已被其他线程确认
            InventoryReservation latest = inventoryMapper.findReservationById(reservationId);
            if (latest != null && "CONFIRMED".equals(latest.getStatus())) {
                return;
            }
            throw new BusinessException("预占记录状态已变更，无法确认");
        }
        if (inventoryMapper.confirm(r.getSkuId(), r.getQuantity()) == 0) {
            // 理论上不会发生（预占时已扣减），但保留防御
            throw new BusinessException("预占库存不足，数据异常");
        }
        recordFlow(r.getSkuId(), "CONFIRM", 0, -r.getQuantity(), r.getQuantity(), 0,
                r.getRefType(), r.getRefId(), "确认扣减（转已售）", null);
    }

    @Transactional
    public void confirmByRef(String refType, Long refId) {
        for (InventoryReservation r : inventoryMapper.findReservationsByRef(refType, refId)) {
            if ("RESERVED".equals(r.getStatus())) {
                confirm(r.getId());
            }
        }
    }

    @Transactional
    public void release(Long reservationId) {
        InventoryReservation r = inventoryMapper.findReservationById(reservationId);
        if (r == null) {
            throw new BusinessException("预占记录不存在");
        }
        if ("RELEASED".equals(r.getStatus())) {
            return; // 幂等
        }
        if (!"RESERVED".equals(r.getStatus())) {
            throw new BusinessException("已确认的预占不能释放");
        }
        if (inventoryMapper.casReservationStatus(reservationId, "RESERVED", "RELEASED") == 0) {
            InventoryReservation latest = inventoryMapper.findReservationById(reservationId);
            if (latest != null && "RELEASED".equals(latest.getStatus())) {
                return;
            }
            throw new BusinessException("预占记录状态已变更，无法释放");
        }
        if (inventoryMapper.release(r.getSkuId(), r.getQuantity()) == 0) {
            throw new BusinessException("预占库存不足，数据异常");
        }
        recordFlow(r.getSkuId(), "RELEASE", r.getQuantity(), -r.getQuantity(), 0, 0,
                r.getRefType(), r.getRefId(), "释放预占", null);
    }

    @Transactional
    public void releaseByRef(String refType, Long refId) {
        for (InventoryReservation r : inventoryMapper.findReservationsByRef(refType, refId)) {
            if ("RESERVED".equals(r.getStatus())) {
                release(r.getId());
            }
        }
    }

    /** 调整某业务单据下所有 RESERVED 预占的过期时间（线下转账审核期间延长占用） */
    @Transactional
    public void extendReservationExpire(String refType, Long refId, LocalDateTime expireAt) {
        inventoryMapper.updateReservationExpire(refType, refId, expireAt);
    }

    /** 释放所有已过期的预占（由定时任务调用） */
    public int releaseExpired() {
        int count = 0;
        for (InventoryReservation r : inventoryMapper.findExpiredReservations()) {
            try {
                release(r.getId());
                count++;
            } catch (Exception ignored) {
                // 单个失败不影响其它预占；下一轮会重试
            }
        }
        return count;
    }

    /** 已售库存回补（阶段 4 退款时使用） */
    @Transactional
    public void restoreSold(Long skuId, int quantity, String refType, Long refId, String remark) {
        if (quantity <= 0) {
            return;
        }
        if (inventoryMapper.restoreSold(skuId, quantity) == 0) {
            throw new BusinessException("已售库存不足，无法回补");
        }
        recordFlow(skuId, "REFUND_RESTORE", quantity, 0, -quantity, 0, refType, refId, remark, null);
    }

    // ------------------------------------------------------------------

    private void recordFlow(Long skuId, String type, int da, int dr, int ds, int df,
                            String refType, Long refId, String remark, Long operatorId) {
        SkuInventory after = inventoryMapper.findBySkuId(skuId);
        InventoryFlow flow = new InventoryFlow();
        flow.setSkuId(skuId);
        flow.setType(type);
        flow.setDeltaAvailable(da);
        flow.setDeltaReserved(dr);
        flow.setDeltaSold(ds);
        flow.setDeltaFrozen(df);
        flow.setAfterAvailable(after.getAvailable());
        flow.setAfterReserved(after.getReserved());
        flow.setAfterSold(after.getSold());
        flow.setAfterFrozen(after.getFrozen());
        flow.setRefType(refType);
        flow.setRefId(refId);
        flow.setRemark(remark);
        flow.setOperatorId(operatorId);
        inventoryMapper.insertFlow(flow);
    }
}