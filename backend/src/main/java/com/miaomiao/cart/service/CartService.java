package com.miaomiao.cart.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.cart.entity.CartItem;
import com.miaomiao.cart.mapper.CartMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.inventory.entity.SkuInventory;
import com.miaomiao.inventory.mapper.InventoryMapper;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import com.miaomiao.shipping.service.FreightService;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CartService {

    private static final int MAX_DISTINCT_ITEMS = 100;
    private static final int MAX_QUANTITY = 999;

    private final CartMapper cartMapper;
    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final CardKeyService cardKeyService;
    private final FreightService freightService;
    private final InventoryMapper inventoryMapper;
    private final ObjectMapper objectMapper;

    // ==================================================================
    // 购物车查询（按店铺分组 + 金额/运费预览）
    // ==================================================================

    public Map<String, Object> getCart(Long userId, String regionCode) {
        List<CartItem> items = cartMapper.listByUser(userId);
        Map<Long, Map<String, Object>> shopGroups = new LinkedHashMap<>();
        BigDecimal totalGoods = BigDecimal.ZERO;
        BigDecimal totalFreight = BigDecimal.ZERO;
        int totalQuantity = 0;
        int selectedItemCount = 0;
        int validItemCount = 0;
        int checkedValidCount = 0;

        for (CartItem item : items) {
            boolean cardKey = isCardKey(item);
            int available = item.getAvailable() == null ? 0 : item.getAvailable();
            if (cardKey) {
                available = (int) Math.min(available, cardKeyService.countAvailable(item.getSkuId()));
            }
            String issue = null;
            if (!"OPEN".equals(item.getShopStatus())) {
                issue = "店铺暂停营业";
            } else if (!"ON_SALE".equals(item.getSpuStatus())) {
                issue = "商品已下架";
            } else if (!"ACTIVE".equals(item.getSkuStatus())) {
                issue = "商品规格已失效";
            } else if (available <= 0) {
                issue = "商品已售罄";
            } else if (available < item.getQuantity()) {
                issue = "库存不足，仅剩 " + available + " 件";
            }
            boolean valid = issue == null;
            boolean effectiveChecked = valid && Boolean.TRUE.equals(item.getChecked());
            if (valid) {
                validItemCount++;
                if (effectiveChecked) checkedValidCount++;
            }

            BigDecimal price = item.getPrice() == null ? BigDecimal.ZERO : item.getPrice();
            BigDecimal subtotal = price.multiply(BigDecimal.valueOf(item.getQuantity())).setScale(2, RoundingMode.HALF_UP);

            Map<String, Object> iv = new LinkedHashMap<>();
            iv.put("id", item.getId());
            iv.put("shopId", item.getShopId());
            iv.put("shopName", item.getShopName());
            iv.put("spuId", item.getSpuId());
            iv.put("skuId", item.getSkuId());
            iv.put("spuName", item.getSpuName());
            iv.put("subtitle", item.getSubtitle());
            iv.put("image", item.getSkuImage() != null && !item.getSkuImage().isBlank() ? item.getSkuImage() : item.getMainImage());
            iv.put("skuCode", item.getSkuCode());
            iv.put("spec", parseSpec(item.getSpecJson()));
            iv.put("price", price);
            iv.put("originalPrice", item.getOriginalPrice());
            iv.put("quantity", item.getQuantity());
            iv.put("available", available);
            iv.put("checked", effectiveChecked);
            iv.put("valid", valid);
            iv.put("issue", issue);
            iv.put("productType", item.getProductType());
            iv.put("virtual", "VIRTUAL".equals(item.getProductType()));
            iv.put("cardKey", cardKey);
            iv.put("subtotal", subtotal);

            Map<String, Object> group = shopGroups.computeIfAbsent(item.getShopId(), k -> {
                Map<String, Object> g = new LinkedHashMap<>();
                g.put("shopId", k);
                g.put("shopName", item.getShopName());
                g.put("items", new ArrayList<Map<String, Object>>());
                return g;
            });
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> gItems = (List<Map<String, Object>>) group.get("items");
            gItems.add(iv);
        }

        for (Map<String, Object> group : shopGroups.values()) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> gItems = (List<Map<String, Object>>) group.get("items");
            BigDecimal goodsAmount = BigDecimal.ZERO;
            // 按运费模板聚合：同一模板下商品合并计件/计重并判断满额包邮
            Map<Long, long[]> templatePieces = new LinkedHashMap<>();
            Map<Long, long[]> templateWeight = new LinkedHashMap<>();
            Map<Long, BigDecimal> templateAmount = new LinkedHashMap<>();
            int selectedCount = 0;
            int groupSelectedQuantity = 0;
            int physicalSelected = 0;
            for (Map<String, Object> iv : gItems) {
                if (!Boolean.TRUE.equals(iv.get("checked"))) continue;
                selectedCount++;
                groupSelectedQuantity += (Integer) iv.get("quantity");
                BigDecimal subtotal = (BigDecimal) iv.get("subtotal");
                goodsAmount = goodsAmount.add(subtotal);
                totalQuantity += (Integer) iv.get("quantity");
                if (!Boolean.TRUE.equals(iv.get("virtual"))) {
                    physicalSelected++;
                    CartItem raw = items.stream().filter(x -> x.getId().equals(iv.get("id"))).findFirst().orElse(null);
                    Long tplId = raw == null ? null : raw.getFreightTemplateId();
                    if (tplId != null) {
                        int qty = (Integer) iv.get("quantity");
                        int weight = raw.getWeightGrams() == null ? 0 : raw.getWeightGrams();
                        templatePieces.computeIfAbsent(tplId, k -> new long[1])[0] += qty;
                        templateWeight.computeIfAbsent(tplId, k -> new long[1])[0] += (long) qty * weight;
                        templateAmount.merge(tplId, subtotal, BigDecimal::add);
                    }
                }
            }
            BigDecimal freight = BigDecimal.ZERO;
            String freightWarning = null;
            for (Long tplId : templateAmount.keySet()) {
                try {
                    BigDecimal fee = freightService.calculate(tplId, regionCode,
                            (int) templatePieces.get(tplId)[0], (int) templateWeight.get(tplId)[0], templateAmount.get(tplId));
                    freight = freight.add(fee);
                } catch (BusinessException e) {
                    freightWarning = e.getMessage();
                }
            }
            freight = freight.setScale(2, RoundingMode.HALF_UP);
            goodsAmount = goodsAmount.setScale(2, RoundingMode.HALF_UP);
            group.put("selectedCount", selectedCount);
            group.put("selectedQuantity", groupSelectedQuantity);
            group.put("goodsAmount", goodsAmount);
            group.put("freight", freight);
            group.put("totalAmount", goodsAmount.add(freight));
            group.put("freightWarning", freightWarning);
            if (selectedCount > 0) {
                selectedItemCount += selectedCount;
                totalGoods = totalGoods.add(goodsAmount);
                totalFreight = totalFreight.add(freight);
            }
            // 未选中商品时不展示运费
            if (selectedCount == 0) {
                group.put("freight", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                group.put("totalAmount", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            }
            group.put("physicalSelected", physicalSelected);
        }

        totalGoods = totalGoods.setScale(2, RoundingMode.HALF_UP);
        totalFreight = totalFreight.setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("shops", new ArrayList<>(shopGroups.values()));
        result.put("itemCount", items.size());
        result.put("selectedItemCount", selectedItemCount);
        result.put("selectedQuantity", totalQuantity);
        result.put("totalGoodsAmount", totalGoods);
        result.put("totalFreight", totalFreight);
        result.put("payableAmount", totalGoods.add(totalFreight));
        result.put("allChecked", validItemCount > 0 && checkedValidCount == validItemCount);
        result.put("hasInvalidItems", validItemCount < items.size());
        result.put("regionCode", regionCode == null ? "" : regionCode.trim().toUpperCase());
        return result;
    }

    public Map<String, Object> count(Long userId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", cartMapper.sumQuantity(userId));
        m.put("distinctCount", cartMapper.countDistinct(userId));
        return m;
    }

    // ==================================================================
    // 购物车变更
    // ==================================================================

    @Transactional
    public Map<String, Object> addItem(Long userId, Long skuId, Integer quantity) {
        if (skuId == null) {
            throw new BusinessException("请选择商品规格");
        }
        int qty = quantity == null ? 1 : quantity;
        if (qty < 1 || qty > MAX_QUANTITY) {
            throw new BusinessException("购买数量需在 1 ~ " + MAX_QUANTITY + " 之间");
        }
        ProductSku sku = productMapper.findSkuById(skuId);
        if (sku == null || !"ACTIVE".equals(sku.getStatus())) {
            throw new BusinessException(404, "商品规格不存在或已失效");
        }
        ProductSpu spu = productMapper.findSpuById(sku.getSpuId());
        if (spu == null || !"ON_SALE".equals(spu.getStatus())) {
            throw new BusinessException("商品已下架，暂不能加入购物车");
        }
        Shop shop = shopMapper.findById(spu.getShopId());
        if (shop == null || !"OPEN".equals(shop.getStatus())) {
            throw new BusinessException("店铺暂停营业，暂不能购买");
        }
        CartItem existing = cartMapper.findViewBySku(userId, skuId);
        if (existing == null && cartMapper.countDistinct(userId) >= MAX_DISTINCT_ITEMS) {
            throw new BusinessException("购物车商品种类已达上限（" + MAX_DISTINCT_ITEMS + " 种）");
        }
        int finalQty = qty + (existing == null ? 0 : existing.getQuantity());
        if (finalQty > MAX_QUANTITY) {
            throw new BusinessException("同一规格最多购买 " + MAX_QUANTITY + " 件");
        }
        int available = availableFor(spu, sku.getId(), existing == null ? null : existing.getAvailable());
        if (available < finalQty) {
            throw new BusinessException("库存不足，当前最多可购买 " + Math.max(available, 0) + " 件");
        }
        CartItem item = new CartItem();
        item.setUserId(userId);
        item.setShopId(spu.getShopId());
        item.setSpuId(spu.getId());
        item.setSkuId(skuId);
        item.setQuantity(qty);
        item.setChecked(true);
        cartMapper.upsertAdd(item);
        // 二次校验（并发加购可能超出库存），不满足则事务回滚
        CartItem merged = cartMapper.findViewBySku(userId, skuId);
        if (merged == null || merged.getQuantity() > available || merged.getQuantity() > MAX_QUANTITY) {
            throw new BusinessException("库存不足，当前最多可购买 " + Math.max(available, 0) + " 件");
        }
        return getCart(userId, null);
    }

    @Transactional
    public Map<String, Object> updateItem(Long userId, Long itemId, Integer quantity, Boolean checked) {
        CartItem item = cartMapper.findView(itemId, userId);
        if (item == null) {
            throw new BusinessException(404, "购物车商品不存在");
        }
        if (quantity != null) {
            if (quantity < 1 || quantity > MAX_QUANTITY) {
                throw new BusinessException("购买数量需在 1 ~ " + MAX_QUANTITY + " 之间");
            }
            if (!"OPEN".equals(item.getShopStatus()) || !"ON_SALE".equals(item.getSpuStatus())
                    || !"ACTIVE".equals(item.getSkuStatus())) {
                throw new BusinessException("商品已失效，无法修改数量");
            }
            ProductSpu spu = productMapper.findSpuById(item.getSpuId());
            int available = availableFor(spu, item.getSkuId(), item.getAvailable());
            if (quantity > available) {
                throw new BusinessException("库存不足，当前最多可购买 " + Math.max(available, 0) + " 件");
            }
            cartMapper.updateQuantity(itemId, userId, quantity);
        }
        if (checked != null) {
            cartMapper.updateChecked(itemId, userId, checked);
        }
        return getCart(userId, null);
    }

    @Transactional
    public Map<String, Object> checkAll(Long userId, boolean checked) {
        cartMapper.updateCheckedAll(userId, checked);
        return getCart(userId, null);
    }

    public Map<String, Object> removeItem(Long userId, Long itemId) {
        int rows = cartMapper.delete(itemId, userId);
        if (rows == 0) {
            throw new BusinessException(404, "购物车商品不存在");
        }
        return getCart(userId, null);
    }

    public Map<String, Object> removeChecked(Long userId) {
        cartMapper.deleteChecked(userId);
        return getCart(userId, null);
    }

    public Map<String, Object> removeBatch(Long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要删除的商品");
        }
        cartMapper.deleteByIds(userId, ids);
        return getCart(userId, null);
    }

    // ==================================================================
    // 内部工具
    // ==================================================================

    private boolean isCardKey(CartItem item) {
        return "VIRTUAL".equals(item.getProductType()) && "CARD_KEY".equals(item.getVirtualDeliveryType());
    }

    private int availableFor(ProductSpu spu, Long skuId, Integer invAvailable) {
        int base = invAvailable != null ? invAvailable : currentAvailable(skuId);
        if (spu != null && "VIRTUAL".equals(spu.getProductType()) && "CARD_KEY".equals(spu.getVirtualDeliveryType())) {
            base = (int) Math.min(base, cardKeyService.countAvailable(skuId));
        }
        return Math.max(base, 0);
    }

    private int currentAvailable(Long skuId) {
        SkuInventory inv = inventoryMapper.findBySkuId(skuId);
        return inv == null || inv.getAvailable() == null ? 0 : inv.getAvailable();
    }

    private Map<String, Object> parseSpec(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}