package com.miaomiao.product.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.audit.service.AuditService;
import com.miaomiao.cardkey.mapper.CardKeyMapper;
import com.miaomiao.catalog.entity.ProductBrand;
import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.mapper.BrandMapper;
import com.miaomiao.catalog.mapper.CategoryMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.inventory.entity.SkuInventory;
import com.miaomiao.inventory.mapper.InventoryMapper;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.product.dto.ProductRequest;
import com.miaomiao.product.entity.ProductReviewRecord;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.LoginUser;
import com.miaomiao.shipping.service.FreightService;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Set<String> VIRTUAL_DELIVERY_TYPES =
            Set.of("CARD_KEY", "REDEEM_CODE", "DIGITAL_FILE", "MEMBERSHIP", "CUSTOM");

    /** 自动审核：老商家需开店满 30 天，且已有至少 2 件审核通过商品，近 30 天无驳回/冻结 */
    private static final int AUTO_REVIEW_MIN_SHOP_DAYS = 30;
    private static final int AUTO_REVIEW_MIN_APPROVED = 2;
    private static final BigDecimal AUTO_REVIEW_MAX_PRICE = new BigDecimal("2000");
    private static final List<String> AUTO_REVIEW_BLOCK_WORDS = List.of(
            "药品", "处方", "医疗器械", "烟", "电子烟", "酒", "壮阳", "减肥药", "枪支", "刀具",
            "高仿", "a货", "仿牌", "活体", "野生动物", "代币", "金融理财", "传销");

    private final ProductMapper productMapper;
    private final ShopMapper shopMapper;
    private final ShopAccessService shopAccess;
    private final CategoryMapper categoryMapper;
    private final BrandMapper brandMapper;
    private final FreightService freightService;
    private final InventoryMapper inventoryMapper;
    private final InventoryService inventoryService;
    private final CardKeyMapper cardKeyMapper;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;

    // ==================================================================
    // 商家端
    // ==================================================================

    public PageResult<ProductSpu> listShopProducts(Long userId, Long shopId, String status, String keyword,
                                                   int page, int size) {
        shopAccess.requireShopAccess(userId, shopId);
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        String kw = keyword == null || keyword.isBlank() ? null : keyword.trim();
        List<ProductSpu> list = productMapper.searchSpus(shopId, st, kw, (p - 1) * s, s);
        long total = productMapper.countSpus(shopId, st, kw);
        for (ProductSpu spu : list) {
            List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId());
            for (ProductSku sku : skus) {
                SkuInventory inv = inventoryMapper.findBySkuId(sku.getId());
                sku.setStockAvailable(inv == null ? 0 : inv.getAvailable());
            }
            spu.setSkus(skus);
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> getSellerProductDetail(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopAccess(userId, shopId);
        ProductSpu spu = requireShopSpu(shopId, spuId);
        return buildSellerDetail(spu);
    }

    @Transactional
    public Map<String, Object> createProduct(Long userId, Long shopId, ProductRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        Shop shop = shopMapper.findById(shopId);
        if (shop == null || !"OPEN".equals(shop.getStatus())) {
            throw new BusinessException("店铺不存在或未开通");
        }
        ProductSpu spu = new ProductSpu();
        spu.setShopId(shopId);
        spu.setMerchantId(shop.getMerchantId());
        spu.setCreatedBy(userId);
        spu.setStatus("DRAFT");
        spu.setApproved(false);
        spu.setSalesCount(0);
        applyRequest(spu, req);
        productMapper.insertSpu(spu);

        Set<String> codes = new HashSet<>();
        validateSkus(req, codes);
        for (ProductRequest.SkuItem item : req.getSkus()) {
            ProductSku sku = new ProductSku();
            sku.setSpuId(spu.getId());
            sku.setSkuCode(item.getSkuCode().trim());
            sku.setSpecJson(toJson(item.getSpec() == null ? Map.of() : item.getSpec()));
            sku.setPrice(item.getPrice());
            sku.setOriginalPrice(item.getOriginalPrice());
            sku.setImageUrl(blankToNull(item.getImageUrl()));
            sku.setStatus("ACTIVE");
            productMapper.insertSku(sku);
            int stock = item.getInitialStock() == null ? 0 : item.getInitialStock();
            if (stock < 0) {
                throw new BusinessException("初始库存不能为负数");
            }
            inventoryService.initStock(sku.getId(), stock);
        }
        auditService.record("PRODUCT_CREATE", "PRODUCT", spu.getId(),
                "shopId=" + shopId + ", name=" + spu.getName(), WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spu.getId()));
    }

    @Transactional
    public Map<String, Object> updateProduct(Long userId, Long shopId, Long spuId, ProductRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        if ("PENDING_REVIEW".equals(spu.getStatus())) {
            throw new BusinessException("商品正在审核中，暂不能编辑");
        }
        if ("FROZEN".equals(spu.getStatus())) {
            throw new BusinessException("商品已被平台冻结，暂不能编辑");
        }
        Shop shop = shopMapper.findById(shopId);
        boolean self = shop != null && "SELF".equals(shop.getShopType());
        String previousStatus = spu.getStatus();
        boolean previouslyApproved = Boolean.TRUE.equals(spu.getApproved());

        applyRequest(spu, req);
        validateSkus(req, new HashSet<>());

        // 重要信息变更后的状态流转
        if (!self) {
            if ("DRAFT".equals(previousStatus)) {
                spu.setStatus("DRAFT");
                spu.setApproved(false);
            } else if ("REJECTED".equals(previousStatus)) {
                spu.setStatus("REJECTED");
                spu.setApproved(false);
            } else {
                // 已上架 / 已通过 / 已下架 的商品被商家编辑后需重新审核
                spu.setStatus("PENDING_REVIEW");
                spu.setApproved(false);
                spu.setRejectReason(null);
            }
        }
        productMapper.updateSpu(spu);

        // 同步 SKU：已有 id 更新、无 id 新增、未出现的置为 DISABLED（不物理删除，保护历史库存/订单引用）
        List<ProductSku> existing = productMapper.listSkusBySpu(spuId);
        Map<Long, ProductSku> existingMap = new LinkedHashMap<>();
        for (ProductSku s : existing) {
            existingMap.put(s.getId(), s);
        }
        Set<Long> keptIds = new HashSet<>();
        for (ProductRequest.SkuItem item : req.getSkus()) {
            // 传了 id 按 id 匹配；未传 id 时按 skuCode 复用已有 SKU，避免编辑时重复创建同一编码
            ProductSku old = item.getId() != null
                    ? existingMap.get(item.getId())
                    : existing.stream()
                    .filter(s -> item.getSkuCode().trim().equals(s.getSkuCode()))
                    .findFirst().orElse(null);
            if (item.getId() != null && old == null) {
                throw new BusinessException("SKU 不属于该商品：" + item.getId());
            }
            if (old != null) {
                ProductSku dup = productMapper.findSkuByCode(spuId, item.getSkuCode().trim(), old.getId());
                if (dup != null) {
                    throw new BusinessException("SKU 编码重复：" + item.getSkuCode());
                }
                old.setSkuCode(item.getSkuCode().trim());
                old.setSpecJson(toJson(item.getSpec() == null ? Map.of() : item.getSpec()));
                old.setPrice(item.getPrice());
                old.setOriginalPrice(item.getOriginalPrice());
                old.setImageUrl(blankToNull(item.getImageUrl()));
                old.setStatus("ACTIVE");
                productMapper.updateSku(old);
                keptIds.add(old.getId());
            } else {
                ProductSku dup = productMapper.findSkuByCode(spuId, item.getSkuCode().trim(), -1L);
                if (dup != null) {
                    throw new BusinessException("SKU 编码重复：" + item.getSkuCode());
                }
                ProductSku sku = new ProductSku();
                sku.setSpuId(spuId);
                sku.setSkuCode(item.getSkuCode().trim());
                sku.setSpecJson(toJson(item.getSpec() == null ? Map.of() : item.getSpec()));
                sku.setPrice(item.getPrice());
                sku.setOriginalPrice(item.getOriginalPrice());
                sku.setImageUrl(blankToNull(item.getImageUrl()));
                sku.setStatus("ACTIVE");
                productMapper.insertSku(sku);
                int stock = item.getInitialStock() == null ? 0 : item.getInitialStock();
                if (stock < 0) {
                    throw new BusinessException("初始库存不能为负数");
                }
                inventoryService.initStock(sku.getId(), stock);
                keptIds.add(sku.getId());
            }
        }
        for (ProductSku old : existing) {
            if (!keptIds.contains(old.getId()) && !"DISABLED".equals(old.getStatus())) {
                old.setStatus("DISABLED");
                productMapper.updateSku(old);
            }
        }
        long activeCount = productMapper.listSkusBySpu(spuId).stream()
                .filter(s -> "ACTIVE".equals(s.getStatus())).count();
        if (activeCount == 0) {
            throw new BusinessException("至少需要保留一个启用中的 SKU");
        }
        if ("PENDING_REVIEW".equals(spu.getStatus()) && !"DRAFT".equals(previousStatus)) {
            productMapper.insertReview(reviewRecord(spuId, "SUBMIT", "商品信息变更，重新提交审核"));
            tryAutoApprove(spuId, shop, previouslyApproved);
        }
        auditService.record("PRODUCT_UPDATE", "PRODUCT", spuId,
                "shopId=" + shopId + ", status=" + previousStatus + "->" + spu.getStatus(), WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    @Transactional
    public Map<String, Object> submitReview(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        boolean canSubmit = "DRAFT".equals(spu.getStatus())
                || "REJECTED".equals(spu.getStatus())
                || ("OFF_SALE".equals(spu.getStatus()) && !Boolean.TRUE.equals(spu.getApproved()));
        if (!canSubmit) {
            throw new BusinessException("仅草稿、被驳回或冻结解冻后的商品可以提交审核");
        }
        ensureActiveSku(spuId);
        Shop shop = shopMapper.findById(shopId);
        boolean self = shop != null && "SELF".equals(shop.getShopType());
        if (self) {
            // 自营商品走内部发布：跳过平台审核，直接上架
            checkPublishable(spu);
            productMapper.updateSpuStatus(spuId, "ON_SALE", true, null);
            productMapper.markOnSale(spuId);
            productMapper.insertReview(reviewRecord(spuId, "SUBMIT", "自营商品内部发布"));
            productMapper.insertReview(reviewRecord(spuId, "ON_SALE", "自营商品内部发布"));
        } else {
            productMapper.updateSpuStatus(spuId, "PENDING_REVIEW", false, null);
            productMapper.insertReview(reviewRecord(spuId, "SUBMIT", null));
            tryAutoApprove(spuId, shop, false);
        }
        auditService.record("PRODUCT_SUBMIT", "PRODUCT", spuId,
                "shopId=" + shopId + ", self=" + self, WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    @Transactional
    public Map<String, Object> publish(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        if (!Boolean.TRUE.equals(spu.getApproved())) {
            throw new BusinessException("商品尚未通过审核，不能上架");
        }
        if (!"APPROVED".equals(spu.getStatus()) && !"OFF_SALE".equals(spu.getStatus())) {
            throw new BusinessException("当前状态不能上架");
        }
        ensureActiveSku(spuId);
        checkPublishable(spu);
        productMapper.updateSpuStatus(spuId, "ON_SALE", true, null);
        productMapper.markOnSale(spuId);
        productMapper.insertReview(reviewRecord(spuId, "ON_SALE", null));
        auditService.record("PRODUCT_ON_SALE", "PRODUCT", spuId, "shopId=" + shopId, WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    @Transactional
    public Map<String, Object> offSale(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        if (!"ON_SALE".equals(spu.getStatus())) {
            throw new BusinessException("仅已上架商品可以下架");
        }
        productMapper.updateSpuStatus(spuId, "OFF_SALE", Boolean.TRUE.equals(spu.getApproved()), null);
        productMapper.insertReview(reviewRecord(spuId, "OFF_SALE", null));
        auditService.record("PRODUCT_OFF_SALE", "PRODUCT", spuId, "shopId=" + shopId, WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    // ==================================================================
    // 平台审核 / 管控
    // ==================================================================

    public PageResult<ProductSpu> listReviewProducts(String status, String keyword, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        String st = status == null || status.isBlank() ? "PENDING_REVIEW" : status.trim().toUpperCase();
        String kw = keyword == null || keyword.isBlank() ? null : keyword.trim();
        List<ProductSpu> list = productMapper.searchSpus(null, st, kw, (p - 1) * s, s);
        long total = productMapper.countSpus(null, st, kw);
        for (ProductSpu spu : list) {
            spu.setSkus(productMapper.listSkusBySpu(spu.getId()));
            ProductReviewRecord auto = productMapper.findLatestAutoApprove(spu.getId());
            if (auto != null) {
                spu.setAutoApproved(true);
                spu.setAutoReviewReason(auto.getReason());
            }
        }
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> adminProductDetail(Long spuId) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) {
            throw new BusinessException("商品不存在");
        }
        return buildSellerDetail(spu);
    }

    @Transactional
    public ProductSpu review(Long spuId, boolean approve, String reason) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) {
            throw new BusinessException("商品不存在");
        }
        if (!"PENDING_REVIEW".equals(spu.getStatus())) {
            throw new BusinessException("该商品当前不在待审核状态");
        }
        if (!approve && (reason == null || reason.isBlank())) {
            throw new BusinessException("驳回必须填写原因");
        }
        if (approve) {
            productMapper.updateSpuStatus(spuId, "APPROVED", true, null);
            productMapper.insertReview(reviewRecord(spuId, "APPROVE", reason));
        } else {
            productMapper.updateSpuStatus(spuId, "REJECTED", false, reason.trim());
            productMapper.insertReview(reviewRecord(spuId, "REJECT", reason.trim()));
        }
        auditService.record("PRODUCT_REVIEW", "PRODUCT", spuId,
                "approve=" + approve + ", reason=" + reason, WebUtils.currentIp(),
                "status=" + spu.getStatus(), "status=" + (approve ? "APPROVED" : "REJECTED"));
        return productMapper.findSpuById(spuId);
    }

    @Transactional
    public ProductSpu freeze(Long spuId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("冻结必须填写原因");
        }
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) {
            throw new BusinessException("商品不存在");
        }
        if ("FROZEN".equals(spu.getStatus()) || "DRAFT".equals(spu.getStatus())
                || "PENDING_REVIEW".equals(spu.getStatus())) {
            throw new BusinessException("当前状态不能冻结");
        }
        productMapper.updateSpuStatus(spuId, "FROZEN", false, reason.trim());
        productMapper.insertReview(reviewRecord(spuId, "FREEZE", reason.trim()));
        auditService.record("PRODUCT_FREEZE", "PRODUCT", spuId, "reason=" + reason, WebUtils.currentIp());
        return productMapper.findSpuById(spuId);
    }

    @Transactional
    public ProductSpu unfreeze(Long spuId, String reason) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) {
            throw new BusinessException("商品不存在");
        }
        if (!"FROZEN".equals(spu.getStatus())) {
            throw new BusinessException("商品未处于冻结状态");
        }
        // 解冻后回到已下架且未通过审核，需商家重新提交审核
        productMapper.updateSpuStatus(spuId, "OFF_SALE", false, null);
        productMapper.insertReview(reviewRecord(spuId, "UNFREEZE", reason));
        auditService.record("PRODUCT_UNFREEZE", "PRODUCT", spuId, "reason=" + reason, WebUtils.currentIp());
        return productMapper.findSpuById(spuId);
    }

    // ==================================================================
    // 公开接口
    // ==================================================================

    public PageResult<ProductSpu> publicList(Long categoryId, String keyword, String sort, int page, int size) {
        return publicList(categoryId, null, keyword, null, null, sort, page, size);
    }

    public PageResult<ProductSpu> publicList(Long categoryId, Long shopId, String keyword,
                                             BigDecimal minPrice, BigDecimal maxPrice,
                                             String sort, int page, int size) {
        return publicList(categoryId, shopId, keyword, minPrice, maxPrice, null, sort, page, size);
    }

    public PageResult<ProductSpu> publicList(Long categoryId, Long shopId, String keyword,
                                             BigDecimal minPrice, BigDecimal maxPrice, Boolean inStock,
                                             String sort, int page, int size) {
        return publicList(categoryId, shopId, null, keyword, minPrice, maxPrice, inStock, null, null, sort, page, size);
    }

    public PageResult<ProductSpu> publicList(Long categoryId, Long shopId, Long brandId, String keyword,
                                             BigDecimal minPrice, BigDecimal maxPrice, Boolean inStock,
                                             Boolean freeShipping, String shipFrom,
                                             String sort, int page, int size) {
        return publicList(categoryId, shopId, brandId, keyword, minPrice, maxPrice, inStock,
                freeShipping, shipFrom, null, null, sort, page, size);
    }

    public PageResult<ProductSpu> publicList(Long categoryId, Long shopId, Long brandId, String keyword,
                                             BigDecimal minPrice, BigDecimal maxPrice, Boolean inStock,
                                             Boolean freeShipping, String shipFrom,
                                             Boolean selfShop, Boolean returnable,
                                             String sort, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 50);
        String kw = keyword == null || keyword.isBlank() ? null : keyword.trim();
        String ship = shipFrom == null || shipFrom.isBlank() ? null : shipFrom.trim();
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BusinessException("最低价不能高于最高价");
        }
        List<ProductSpu> list = productMapper.searchPublic(categoryId, shopId, brandId, kw, minPrice, maxPrice,
                inStock, freeShipping, ship, selfShop, returnable, sort, (p - 1) * s, s);
        attachSkusAndStock(list);
        attachFreightLabels(list);
        long total = productMapper.countPublic(categoryId, shopId, brandId, kw, minPrice, maxPrice,
                inStock, freeShipping, ship, selfShop, returnable);
        return new PageResult<>(list, total, p, s);
    }

    public Map<String, Object> publicDetail(Long spuId) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null || !"ON_SALE".equals(spu.getStatus())) {
            throw new BusinessException(404, "商品不存在或已下架");
        }
        Shop shop = shopMapper.findById(spu.getShopId());
        if (shop == null || !"OPEN".equals(shop.getStatus())) {
            throw new BusinessException(404, "商品所在店铺暂停营业");
        }
        if (spu.getCategoryId() != null) spu.setCategoryName(productMapper.findCategoryName(spu.getCategoryId()));
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("spu", spu);
        List<ProductSku> skus = productMapper.listSkusBySpu(spuId);
        List<Map<String, Object>> skuViews = new ArrayList<>();
        boolean cardKey = "VIRTUAL".equals(spu.getProductType()) && "CARD_KEY".equals(spu.getVirtualDeliveryType());
        for (ProductSku sku : skus) {
            if (!"ACTIVE".equals(sku.getStatus())) {
                continue;
            }
            SkuInventory inv = inventoryMapper.findBySkuId(sku.getId());
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", sku.getId());
            v.put("skuCode", sku.getSkuCode());
            v.put("spec", parseSpec(sku.getSpecJson()));
            v.put("price", sku.getPrice());
            v.put("originalPrice", sku.getOriginalPrice());
            v.put("imageUrl", sku.getImageUrl());
            int available = inv == null ? 0 : inv.getAvailable();
            if (cardKey) {
                long cards = cardKeyMapper.countBySkuAndStatus(sku.getId(), "AVAILABLE");
                available = (int) Math.min(available, cards);
            }
            v.put("available", available);
            skuViews.add(v);
        }
        detail.put("skus", skuViews);
        detail.put("cardKey", cardKey);
        detail.put("autoDelivery", Boolean.TRUE.equals(spu.getAutoDelivery()));
        detail.put("images", parseImages(spu.getImages()));
        detail.put("specDefs", parseJsonList(spu.getSpecDefs()));

        Map<String, Object> shopInfo = new LinkedHashMap<>();
        shopInfo.put("id", shop.getId());
        shopInfo.put("shopName", shop.getShopName());
        shopInfo.put("logoUrl", shop.getLogoUrl());
        shopInfo.put("announcement", shop.getAnnouncement());
        shopInfo.put("description", shop.getDescription());
        shopInfo.put("shopType", shop.getShopType());
        shopInfo.put("rating", jdbcTemplate.queryForObject(
                "SELECT ROUND(AVG(rating),1) FROM product_review WHERE shop_id = ?", BigDecimal.class, shop.getId()));
        shopInfo.put("followers", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_shop_follow WHERE shop_id = ?", Long.class, shop.getId()));
        detail.put("shop", shopInfo);

        Map<String, Object> freightInfo = null;
        if ("PHYSICAL".equals(spu.getProductType()) && spu.getFreightTemplateId() != null) {
            try {
                var t = freightService.requireActiveTemplate(spu.getShopId(), spu.getFreightTemplateId());
                freightInfo = new LinkedHashMap<>();
                freightInfo.put("id", t.getId());
                freightInfo.put("name", t.getName());
                freightInfo.put("chargeType", t.getChargeType());
                freightInfo.put("freeEnabled", t.getFreeEnabled());
                freightInfo.put("freeAmount", t.getFreeAmount());
                List<Map<String, Object>> rules = new ArrayList<>();
                for (var r : t.getRules()) {
                    Map<String, Object> rm = new LinkedHashMap<>();
                    rm.put("regionCodes", r.getRegionCodes());
                    rm.put("firstUnit", r.getFirstUnit());
                    rm.put("firstPrice", r.getFirstPrice());
                    rm.put("additionalUnit", r.getAdditionalUnit());
                    rm.put("additionalPrice", r.getAdditionalPrice());
                    rules.add(rm);
                }
                freightInfo.put("rules", rules);
            } catch (BusinessException ignored) {
                // 运费模板停用时不影响商品详情，下单阶段会再次校验
            }
        }
        detail.put("freightTemplate", freightInfo);
        return detail;
    }

    // ==================================================================
    // 内部方法
    // ==================================================================

    private void applyRequest(ProductSpu spu, ProductRequest req) {
        String name = req.getName() == null ? "" : req.getName().trim();
        if (name.isEmpty() || name.length() > 150) {
            throw new BusinessException("商品名称不能为空且不能超过150个字符");
        }
        ProductCategory category = categoryMapper.findById(req.getCategoryId());
        if (category == null || !"ACTIVE".equals(category.getStatus())) {
            throw new BusinessException("商品分类不存在或已停用");
        }
        ProductBrand brand = null;
        if (req.getBrandId() != null) {
            brand = brandMapper.findById(req.getBrandId());
            if (brand == null || !"ACTIVE".equals(brand.getStatus())) {
                throw new BusinessException("品牌不存在或已停用");
            }
        }
        String type = req.getProductType() == null ? "PHYSICAL" : req.getProductType().trim().toUpperCase();
        if (!"PHYSICAL".equals(type) && !"VIRTUAL".equals(type)) {
            throw new BusinessException("商品类型只能为 PHYSICAL 或 VIRTUAL");
        }
        if ("PHYSICAL".equals(type)) {
            if (req.getFreightTemplateId() == null) {
                throw new BusinessException("实体商品必须选择运费模板");
            }
            freightService.requireActiveTemplate(spu.getShopId(), req.getFreightTemplateId());
            spu.setVirtualDeliveryType("NONE");
            spu.setAutoDelivery(false);
            spu.setVirtualFileUrl(null);
        } else {
            if (req.getFreightTemplateId() != null) {
                throw new BusinessException("虚拟商品不需要运费模板");
            }
            String delivery = req.getVirtualDeliveryType() == null
                    ? "" : req.getVirtualDeliveryType().trim().toUpperCase();
            if (!VIRTUAL_DELIVERY_TYPES.contains(delivery)) {
                throw new BusinessException("虚拟商品交付方式不合法");
            }
            if ("DIGITAL_FILE".equals(delivery)
                    && (req.getVirtualFileUrl() == null || req.getVirtualFileUrl().isBlank())) {
                throw new BusinessException("数字文件交付必须填写文件存储标识");
            }
            spu.setVirtualDeliveryType(delivery);
            spu.setAutoDelivery(Boolean.TRUE.equals(req.getAutoDelivery()) || "CARD_KEY".equals(delivery));
            spu.setVirtualFileUrl(blankToNull(req.getVirtualFileUrl()));
            req.setFreightTemplateId(null);
        }
        validateSpecDefs(req.getSpecDefs());

        spu.setCategoryId(req.getCategoryId());
        spu.setBrandId(req.getBrandId());
        spu.setName(name);
        spu.setSubtitle(blankToNull(req.getSubtitle()));
        String mainImage = blankToNull(req.getMainImage()); if (mainImage == null && req.getImages() != null && !req.getImages().isEmpty()) { mainImage = blankToNull(req.getImages().get(0)); } if (mainImage == null) { throw new BusinessException("请至少上传一张商品主图"); } spu.setMainImage(mainImage);
        spu.setImages(toJson(req.getImages() == null || req.getImages().isEmpty() ? List.of(mainImage) : req.getImages()));
        spu.setDescription(req.getDescription());
        spu.setProductType(type);
        spu.setSpecDefs(toJson(req.getSpecDefs() == null ? List.of() : req.getSpecDefs()));
        spu.setFreightTemplateId(req.getFreightTemplateId());
        spu.setWeightGrams(nonNegative(req.getWeightGrams(), "重量"));
        spu.setLengthMm(nonNegative(req.getLengthMm(), "长度"));
        spu.setWidthMm(nonNegative(req.getWidthMm(), "宽度"));
        spu.setHeightMm(nonNegative(req.getHeightMm(), "高度"));
        spu.setShipAddress(blankToNull(req.getShipAddress()));
    }

    private void validateSpecDefs(List<ProductRequest.SpecDef> defs) {
        if (defs == null || defs.isEmpty()) {
            return;
        }
        if (defs.size() > 5) {
            throw new BusinessException("规格定义最多 5 组");
        }
        Set<String> names = new HashSet<>();
        long combos = 1;
        for (ProductRequest.SpecDef def : defs) {
            if (def.getName() == null || def.getName().isBlank()) {
                throw new BusinessException("规格名称不能为空");
            }
            String n = def.getName().trim();
            if (!names.add(n)) {
                throw new BusinessException("规格名称重复：" + n);
            }
            if (def.getValues() == null || def.getValues().isEmpty()) {
                throw new BusinessException("规格「" + n + "」至少需要一个规格值");
            }
            Set<String> values = new LinkedHashSet<>();
            for (String v : def.getValues()) {
                if (v == null || v.isBlank()) {
                    throw new BusinessException("规格值不能为空");
                }
                if (!values.add(v.trim())) {
                    throw new BusinessException("规格「" + n + "」存在重复规格值");
                }
            }
            combos *= values.size();
        }
        if (combos > 200) {
            throw new BusinessException("规格组合超过 200 个，请精简规格");
        }
    }

    private void validateSkus(ProductRequest req, Set<String> codes) {
        if (req.getSkus() == null || req.getSkus().isEmpty()) {
            throw new BusinessException("至少需要一个 SKU");
        }
        if (req.getSkus().size() > 200) {
            throw new BusinessException("SKU 数量不能超过 200 个");
        }
        Set<String> specNames = new HashSet<>();
        if (req.getSpecDefs() != null) {
            for (ProductRequest.SpecDef def : req.getSpecDefs()) {
                specNames.add(def.getName().trim());
            }
        }
        for (ProductRequest.SkuItem item : req.getSkus()) {
            if (item.getSkuCode() == null || item.getSkuCode().isBlank()) {
                throw new BusinessException("SKU 编码不能为空");
            }
            String code = item.getSkuCode().trim();
            if (code.length() > 64) {
                throw new BusinessException("SKU 编码不能超过64个字符");
            }
            if (!codes.add(code)) {
                throw new BusinessException("SKU 编码重复：" + code);
            }
            if (item.getPrice() == null || item.getPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("SKU 价格不能为空或负数");
            }
            if (item.getPrice().compareTo(new BigDecimal("99999999.99")) > 0) {
                throw new BusinessException("SKU 价格过大");
            }
            if (item.getOriginalPrice() != null && item.getOriginalPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("SKU 原价不能为负数");
            }
            Map<String, String> spec = item.getSpec() == null ? Map.of() : item.getSpec();
            if (!spec.keySet().equals(specNames)) {
                throw new BusinessException("SKU 规格值需与已定义规格完全对应");
            }
            for (ProductRequest.SpecDef def : req.getSpecDefs() == null ? List.<ProductRequest.SpecDef>of() : req.getSpecDefs()) {
                String val = spec.get(def.getName().trim());
                boolean inDefined = def.getValues().stream().anyMatch(v -> v != null && v.trim().equals(val));
                if (!inDefined) {
                    throw new BusinessException("SKU 规格值「" + val + "」不在规格「" + def.getName() + "」的可选值中");
                }
            }
        }
    }

    private void ensureActiveSku(Long spuId) {
        long active = productMapper.listSkusBySpu(spuId).stream()
                .filter(s -> "ACTIVE".equals(s.getStatus())).count();
        if (active == 0) {
            throw new BusinessException("至少需要一个启用中的 SKU");
        }
    }

    /**
     * 老商家低风险商品自动通过：
     * 1) 店铺已开通满 30 天，且已有至少 2 件审核通过商品；
     * 2) 近 30 天无驳回/冻结记录；
     * 3) 实体商品、信息完整、价格不超过 2000 元、名称/描述无高风险词。
     * 新商家、虚拟商品、信息不完整或高风险商品继续留在 PENDING_REVIEW 人工审核。
     */
    private void tryAutoApprove(Long spuId, Shop shop, boolean previouslyApproved) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null || !"PENDING_REVIEW".equals(spu.getStatus())) {
            return;
        }
        if (shop == null || !"OPEN".equals(shop.getStatus()) || "SELF".equals(shop.getShopType())) {
            return;
        }
        if (shop.getCreatedAt() == null
                || shop.getCreatedAt().isAfter(LocalDateTime.now().minusDays(AUTO_REVIEW_MIN_SHOP_DAYS))) {
            return;
        }
        int approved = productMapper.countApprovedByShop(shop.getId()) + (previouslyApproved ? 1 : 0);
        if (approved < AUTO_REVIEW_MIN_APPROVED) {
            return;
        }
        if (productMapper.countRecentRiskByShop(shop.getId()) > 0) {
            return;
        }
        if (!isLowRiskProduct(spu)) {
            return;
        }
        try {
            checkPublishable(spu);
        } catch (BusinessException e) {
            return;
        }
        String reason = "系统自动审核：老商家（开店满 " + AUTO_REVIEW_MIN_SHOP_DAYS
                + " 天、已有至少 " + AUTO_REVIEW_MIN_APPROVED + " 件已通过商品、近 30 天无驳回/冻结）"
                + " + 低风险实体商品（信息完整、价格不超过 " + AUTO_REVIEW_MAX_PRICE.stripTrailingZeros().toPlainString()
                + " 元、无高风险词）";
        productMapper.updateSpuStatus(spuId, "APPROVED", true, null);
        productMapper.insertReview(systemReviewRecord(spuId, "AUTO_APPROVE", reason));
        auditService.record("PRODUCT_AUTO_APPROVE", "PRODUCT", spuId,
                "shopId=" + shop.getId() + ", reason=" + reason, WebUtils.currentIp(),
                "status=" + spu.getStatus(), "status=APPROVED");
    }

    private boolean isLowRiskProduct(ProductSpu spu) {
        if (!"PHYSICAL".equals(spu.getProductType()) || spu.getCategoryId() == null) {
            return false;
        }
        String mainImage = spu.getMainImage();
        if (mainImage == null || mainImage.isBlank() || mainImage.contains("[object")) {
            return false;
        }
        String description = spu.getDescription();
        if (description == null || description.trim().length() < 20) {
            return false;
        }
        String text = ((spu.getName() == null ? "" : spu.getName()) + " "
                + (spu.getSubtitle() == null ? "" : spu.getSubtitle()) + " "
                + description).toLowerCase();
        for (String word : AUTO_REVIEW_BLOCK_WORDS) {
            if (text.contains(word)) {
                return false;
            }
        }
        List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId());
        boolean hasActive = false;
        BigDecimal maxPrice = null;
        for (ProductSku sku : skus) {
            if (!"ACTIVE".equals(sku.getStatus()) || sku.getPrice() == null) {
                continue;
            }
            if (sku.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
                return false;
            }
            hasActive = true;
            if (maxPrice == null || sku.getPrice().compareTo(maxPrice) > 0) {
                maxPrice = sku.getPrice();
            }
        }
        return hasActive && maxPrice != null && maxPrice.compareTo(AUTO_REVIEW_MAX_PRICE) <= 0;
    }

    private void checkPublishable(ProductSpu spu) {
        if ("PHYSICAL".equals(spu.getProductType())) {
            if (spu.getFreightTemplateId() == null) {
                throw new BusinessException("实体商品未配置运费模板，不能上架");
            }
            freightService.requireActiveTemplate(spu.getShopId(), spu.getFreightTemplateId());
        } else if ("CARD_KEY".equals(spu.getVirtualDeliveryType())) {
            List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId());
            boolean any = false;
            for (ProductSku sku : skus) {
                if ("ACTIVE".equals(sku.getStatus())
                        && cardKeyMapper.countBySkuAndStatus(sku.getId(), "AVAILABLE") > 0) {
                    any = true;
                }
            }
            if (!any) {
                throw new BusinessException("卡密商品至少需要导入可用卡密后才能上架");
            }
        }
    }

    private ProductSpu requireShopSpu(Long shopId, Long spuId) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null || !spu.getShopId().equals(shopId)) {
            throw new BusinessException("商品不存在或不属于当前店铺");
        }
        return spu;
    }

    private Map<String, Object> buildSellerDetail(ProductSpu spu) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("spu", spu);
        List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId());
        boolean cardKey = "VIRTUAL".equals(spu.getProductType()) && "CARD_KEY".equals(spu.getVirtualDeliveryType());
        List<Map<String, Object>> skuViews = new ArrayList<>();
        for (ProductSku sku : skus) {
            SkuInventory inv = inventoryMapper.findBySkuId(sku.getId());
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", sku.getId());
            v.put("spuId", sku.getSpuId());
            v.put("skuCode", sku.getSkuCode());
            v.put("spec", parseSpec(sku.getSpecJson()));
            v.put("specJson", sku.getSpecJson());
            v.put("price", sku.getPrice());
            v.put("originalPrice", sku.getOriginalPrice());
            v.put("imageUrl", sku.getImageUrl());
            v.put("status", sku.getStatus());
            v.put("available", inv == null ? 0 : inv.getAvailable());
            v.put("reserved", inv == null ? 0 : inv.getReserved());
            v.put("sold", inv == null ? 0 : inv.getSold());
            v.put("frozen", inv == null ? 0 : inv.getFrozen());
            if (cardKey) {
                v.put("cardAvailable", cardKeyMapper.countBySkuAndStatus(sku.getId(), "AVAILABLE"));
            }
            skuViews.add(v);
        }
        detail.put("skus", skuViews);
        detail.put("cardKey", cardKey);
        detail.put("reviews", productMapper.listReviews(spu.getId()));
        ProductReviewRecord autoReview = productMapper.findLatestAutoApprove(spu.getId());
        detail.put("autoReviewed", autoReview != null);
        detail.put("autoReviewReason", autoReview == null ? null : autoReview.getReason());
        return detail;
    }

    private void attachSkusAndStock(List<ProductSpu> list) {
        if (list.isEmpty()) {
            return;
        }
        List<Long> ids = list.stream().map(ProductSpu::getId).toList();
        List<ProductSku> all = productMapper.listSkusBySpuIds(ids);
        Map<Long, List<ProductSku>> grouped = new HashMap<>();
        for (ProductSku sku : all) {
            if ("ACTIVE".equals(sku.getStatus())) {
                grouped.computeIfAbsent(sku.getSpuId(), k -> new ArrayList<>()).add(sku);
            }
        }
        for (ProductSpu spu : list) {
            List<ProductSku> skus = grouped.getOrDefault(spu.getId(), List.of());
            spu.setSkus(skus);
            BigDecimal min = null;
            BigDecimal max = null;
            for (ProductSku sku : skus) {
                if (sku.getPrice() == null) continue;
                if (min == null || sku.getPrice().compareTo(min) < 0) min = sku.getPrice();
                if (max == null || sku.getPrice().compareTo(max) > 0) max = sku.getPrice();
            }
            spu.setMinPrice(min);
            spu.setMaxPrice(max);
        }
    }

    /** 公开列表补充运费标签：包邮或首件运费，避免卡片把有运费商品误标为包邮 */
    private void attachFreightLabels(List<ProductSpu> list) {
        Map<String, String> cache = new HashMap<>();
        for (ProductSpu spu : list) {
            if ("VIRTUAL".equals(spu.getProductType())) {
                spu.setFreightLabel("虚拟发货");
                continue;
            }
            if (spu.getFreightTemplateId() == null) {
                spu.setFreightLabel("运费待确认");
                continue;
            }
            String key = spu.getShopId() + ":" + spu.getFreightTemplateId();
            String label = cache.get(key);
            if (label == null) {
                try {
                    var t = freightService.requireActiveTemplate(spu.getShopId(), spu.getFreightTemplateId());
                    BigDecimal minFirst = null;
                    if (t.getRules() != null) {
                        for (var rule : t.getRules()) {
                            if (rule.getFirstPrice() == null) continue;
                            if (minFirst == null || rule.getFirstPrice().compareTo(minFirst) < 0) {
                                minFirst = rule.getFirstPrice();
                            }
                        }
                    }
                    boolean free = Boolean.TRUE.equals(t.getFreeEnabled())
                            && (t.getFreeAmount() == null || t.getFreeAmount().compareTo(BigDecimal.ZERO) <= 0)
                            && (minFirst == null || minFirst.compareTo(BigDecimal.ZERO) <= 0);
                    if (free || (minFirst != null && minFirst.compareTo(BigDecimal.ZERO) <= 0)) {
                        label = "包邮";
                        spu.setFreightFirstPrice(BigDecimal.ZERO);
                    } else if (minFirst != null) {
                        label = "运费 ¥" + minFirst.setScale(2, RoundingMode.HALF_UP).toPlainString();
                        spu.setFreightFirstPrice(minFirst);
                    } else if (Boolean.TRUE.equals(t.getFreeEnabled()) && t.getFreeAmount() != null) {
                        label = "满 ¥" + t.getFreeAmount().stripTrailingZeros().toPlainString() + " 包邮";
                    } else {
                        label = "运费待确认";
                    }
                } catch (Exception e) {
                    label = "运费待确认";
                }
                cache.put(key, label);
            }
            spu.setFreightLabel(label);
        }
    }

    private ProductReviewRecord reviewRecord(Long spuId, String action, String reason) {
        LoginUser user = AuthContext.get();
        ProductReviewRecord r = new ProductReviewRecord();
        r.setSpuId(spuId);
        r.setAction(action);
        r.setOperatorId(user == null ? null : user.getUserId());
        r.setOperatorName(user == null ? "系统" : (user.getNickname() != null ? user.getNickname() : user.getUsername()));
        r.setReason(reason);
        return r;
    }

    private ProductReviewRecord systemReviewRecord(Long spuId, String action, String reason) {
        ProductReviewRecord r = new ProductReviewRecord();
        r.setSpuId(spuId);
        r.setAction(action);
        r.setOperatorId(null);
        r.setOperatorName("系统自动审核");
        r.setReason(reason);
        return r;
    }

    private int nonNegative(Integer value, String label) {
        if (value == null) {
            return 0;
        }
        if (value < 0) {
            throw new BusinessException(label + "不能为负数");
        }
        return value;
    }

    private String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException("数据序列化失败");
        }
    }

    private Map<String, String> parseSpec(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<String> parseImages(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<Object> parseJsonList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Object>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
