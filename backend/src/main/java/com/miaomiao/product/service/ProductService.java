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
import com.miaomiao.config.PlatformConfigService;
import com.miaomiao.inventory.entity.SkuInventory;
import com.miaomiao.inventory.mapper.InventoryMapper;
import com.miaomiao.inventory.service.InventoryService;
import com.miaomiao.product.dto.ProductRequest;
import com.miaomiao.product.entity.ProductReviewRecord;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import com.miaomiao.risk.service.RiskService;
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
            Set.of("CARD_KEY", "REDEEM_CODE", "DIGITAL_FILE", "MEMBERSHIP");

    /** 观察期：人工审通过件数与天数读系统配置，满足后转全自动 */
    private static final BigDecimal MIN_ALLOWED_PRICE = new BigDecimal("0.01");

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
    private final RiskService riskService;
    private final PlatformConfigService platformConfigService;

    // ==================================================================
    // 商家端
    // ==================================================================

    /** 商家需要新品牌时自动创建「待完善」品牌，先可用，运营事后合并去重 */
    @Transactional
    public Map<String, Object> ensureBrand(Long userId, Long shopId, String rawName) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        String name = rawName == null ? "" : rawName.trim();
        if (name.length() < 1 || name.length() > 50) throw new BusinessException("品牌名称需为 1~50 个字");
        String hit = riskService.sensitiveHit(name);
        if (hit != null) throw new BusinessException("品牌名称包含敏感词「" + hit + "」");
        for (ProductBrand b : brandMapper.findAll()) {
            if (b.getName() != null && b.getName().equalsIgnoreCase(name)) {
                return Map.of("id", b.getId(), "name", b.getName(), "status", b.getStatus(), "created", false);
            }
        }
        ProductBrand brand = new ProductBrand();
        brand.setName(name);
        brand.setDescription("商家新建，待运营完善");
        brand.setStatus("ACTIVE");
        brandMapper.insert(brand);
        riskService.recordException("BRAND", "LOW", "商家新建了待完善品牌",
                "店铺 #" + shopId + " 新建品牌「" + name + "」，请运营核实并合并重复品牌。",
                "BRAND", brand.getId(), shopId);
        return Map.of("id", brand.getId(), "name", brand.getName(), "status", brand.getStatus(), "created", true);
    }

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
            List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId()).stream()
                    .filter(sku -> "ACTIVE".equals(sku.getStatus())).toList();
            for (ProductSku sku : skus) {
                SkuInventory inv = inventoryMapper.findBySkuId(sku.getId());
                sku.setStockAvailable(inv == null ? 0 : inv.getAvailable());
            }
            spu.setSkus(skus);
            spu.setPendingRevision(latestPendingRevision(spu.getId()));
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
        spu.setStatus("PENDING_REVIEW");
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
        // 发布即进入机器审核：能自动判断的直接上架，拦下的进异常清单，新商家前 N 件进人工（N 读系统配置）
        ProductSpu saved = productMapper.findSpuById(spu.getId());
        runMachineReview(saved, shop);
        auditService.record("PRODUCT_CREATE", "PRODUCT", spu.getId(),
                "shopId=" + shopId + ", name=" + spu.getName(), WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spu.getId()));
    }

    @Transactional
    public Map<String, Object> updateProduct(Long userId, Long shopId, Long spuId, ProductRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        requireShopOpen(shopId);
        if ("PENDING_REVIEW".equals(spu.getStatus())) {
            throw new BusinessException("商品正在人工审核中，暂不能编辑");
        }
        if ("FROZEN".equals(spu.getStatus())) {
            throw new BusinessException("商品已被平台冻结，暂不能编辑；可先提交申诉");
        }
        Shop shop = shopMapper.findById(shopId);
        boolean self = shop != null && "SELF".equals(shop.getShopType());
        String previousStatus = spu.getStatus();
        boolean importantChanged = importantChanged(spu, req);

        // 已上架商品改标题/主图/类目/品牌：旧版继续卖，新版进改版审核，不直接下架
        if (importantChanged && !self && "ON_SALE".equals(previousStatus)) {
            String oldName = spu.getName();
            String oldSubtitle = spu.getSubtitle();
            String oldMainImage = spu.getMainImage();
            String oldImages = spu.getImages();
            Long oldCategoryId = spu.getCategoryId();
            Long oldBrandId = spu.getBrandId();

            requireEditPriceWithinManualLine(req);
            Long revisionId = insertRevision(spuId, shopId, userId, req);
            String block = revisionBlockReason(req);
            // 硬拦截（敏感词/缺主图等）才直接驳回；虚拟首件、敏感类目、高价等必须生成可处理的人工复核单，不能把商家堵死
            String manual = requestManualReason(req, shop);
            if (block != null) {
                jdbcTemplate.update("""
                        UPDATE product_revision SET status = 'REJECTED', reason = ?, reviewed_at = NOW() WHERE id = ?
                        """, block, revisionId);
                riskService.recordException("PRODUCT_REVISION", "MEDIUM", "商品改版被机器拦截",
                        "商品「" + oldName + "」改版未通过：" + block + "；旧版继续销售。",
                        "PRODUCT", spuId, shopId);
                riskService.notifyShop(shopId, "商品改版未通过", "「" + oldName + "」改版原因：" + block + "，旧版仍正常销售。", "PRODUCT", spuId);
            } else if (manual != null) {
                jdbcTemplate.update("""
                        UPDATE product_revision SET status = 'PENDING', reason = ? WHERE id = ?
                        """, manual, revisionId);
                riskService.notifyShop(shopId, "商品改版审核中",
                        "「" + oldName + "」新版信息需人工复核：" + manual + "；旧版继续正常销售，复核通过后才切换。", "PRODUCT", spuId);
            } else if (autoEligible(shop) && !sensitiveCategory(req.getCategoryId())
                    && virtualCardStockAvailable(req, spuId)) {
                applyFullRevision(spuId, req);
                jdbcTemplate.update("""
                        UPDATE product_revision SET status = 'APPROVED', reason = '系统自动通过改版，旧版无缝切换', reviewed_at = NOW()
                        WHERE id = ?
                        """, revisionId);
                productMapper.insertReview(systemReviewRecord(spuId, "AUTO_APPROVE", "已上架商品改版自动通过，未下架"));
                riskService.notifyShop(shopId, "商品改版已生效", "「" + req.getName().trim() + "」新标题/主图已自动通过并切换到新版，未影响销售。", "PRODUCT", spuId);
            } else {
                jdbcTemplate.update("UPDATE product_revision SET status = 'PENDING' WHERE id = ?", revisionId);
                riskService.notifyShop(shopId, "商品改版审核中", "「" + oldName + "」的新版信息正在审核，旧版继续正常销售。", "PRODUCT", spuId);
            }
            auditService.record("PRODUCT_REVISION", "PRODUCT", spuId,
                    "shopId=" + shopId + ", revisionId=" + revisionId, WebUtils.currentIp());
            return buildSellerDetail(productMapper.findSpuById(spuId));
        }

        // 编辑同样跑发布时的机器/人工审核规则：敏感词、超高价、虚拟首件等不能被改价/改描述绕过
        requireEditPriceWithinManualLine(req);
        String editHit = riskService.sensitiveHit(req.getName(), req.getSubtitle(), req.getDescription());
        if (editHit != null) {
            throw new BusinessException("标题、副标题或描述包含敏感词「" + editHit + "」，修改未保存");
        }
        String editManual = requestManualReason(req, shop);
        if (editManual != null && "ON_SALE".equals(previousStatus)) {
            throw new BusinessException("本次修改触发人工复核（" + editManual + "），已拦截且未保存；请下调价格或修改内容后重试");
        }
        applyRequest(spu, req);
        validateSkus(req, new HashSet<>());
        if (!self) {
            // 价格/库存/规格/运费即时生效，不重审、不下架；仅草稿和已驳回保持原状态
            if ("DRAFT".equals(previousStatus)) {
                spu.setStatus("DRAFT");
                spu.setApproved(false);
            } else if ("REJECTED".equals(previousStatus)) {
                spu.setStatus("REJECTED");
                spu.setApproved(false);
            } else if ("ON_SALE".equals(previousStatus)) {
                spu.setStatus("ON_SALE");
                spu.setApproved(true);
                spu.setRejectReason(null);
            } else if ("APPROVED".equals(previousStatus)) {
                spu.setStatus("APPROVED");
                spu.setApproved(true);
            } else if ("OFF_SALE".equals(previousStatus)) {
                spu.setStatus("OFF_SALE");
            }
        }
        productMapper.updateSpu(spu);
        syncSkus(spuId, req);

        auditService.record("PRODUCT_UPDATE", "PRODUCT", spuId,
                "shopId=" + shopId + ", status=" + previousStatus + "->" + spu.getStatus(), WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    @Transactional
    public Map<String, Object> submitReview(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        requireShopOpen(shopId);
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
            productMapper.insertReview(reviewRecord(spuId, "SUBMIT", "商家提交发布，进入机器审核"));
            runMachineReview(productMapper.findSpuById(spuId), shop);
        }
        auditService.record("PRODUCT_SUBMIT", "PRODUCT", spuId,
                "shopId=" + shopId + ", self=" + self, WebUtils.currentIp());
        return buildSellerDetail(productMapper.findSpuById(spuId));
    }

    @Transactional
    public Map<String, Object> publish(Long userId, Long shopId, Long spuId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:product:manage");
        ProductSpu spu = requireShopSpu(shopId, spuId);
        requireShopOpen(shopId);
        if (!Boolean.TRUE.equals(spu.getApproved())) {
            throw new BusinessException("商品尚未通过审核，不能上架");
        }
        if (!"APPROVED".equals(spu.getStatus()) && !"OFF_SALE".equals(spu.getStatus())) {
            throw new BusinessException("当前状态不能上架");
        }
        ensureActiveSku(spuId);
        Shop publishShop = shopMapper.findById(shopId);
        String publishBlock = machineBlockReason(spu);
        if (publishBlock != null) {
            throw new BusinessException("上架被机器拦截：" + publishBlock);
        }
        String publishManual = manualReviewReason(spu, publishShop);
        if (publishManual != null) {
            productMapper.updateSpuStatus(spuId, "PENDING_REVIEW", false, publishManual);
            productMapper.insertReview(systemReviewRecord(spuId, "SUBMIT", "上架转人工审核：" + publishManual));
            riskService.notifyShop(shopId, "商品已提交，等待人工复核",
                    "「" + spu.getName() + "」暂不可售：" + publishManual + "。复核通过后会自动上架。", "PRODUCT", spuId);
            return buildSellerDetail(productMapper.findSpuById(spuId));
        }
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
            spu.setPendingRevision(latestPendingRevision(spu.getId()));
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
            // 人工审核通过即上架，不再让商家手动点第二次“上架”
            checkPublishable(spu);
            productMapper.updateSpuStatus(spuId, "ON_SALE", true, null);
            productMapper.markOnSale(spuId);
            productMapper.insertReview(reviewRecord(spuId, "APPROVE", reason));
            productMapper.insertReview(systemReviewRecord(spuId, "ON_SALE", "人工审核通过后自动上架"));
            riskService.notifyShop(spu.getShopId(), "商品审核通过并已上架",
                    "「" + spu.getName() + "」已通过人工审核，现已直接上架销售。", "PRODUCT", spuId);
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
        if ("FROZEN".equals(spu.getStatus()) || "DRAFT".equals(spu.getStatus())) {
            throw new BusinessException("当前状态不能冻结");
        }
        riskService.freezeProduct(spuId, reason.trim());
        riskService.recordException("PRODUCT_FREEZE", "HIGH", "平台强制下架商品",
                "商品「" + spu.getName() + "」被冻结：" + reason, "PRODUCT", spuId, spu.getShopId());
        riskService.recordViolation(spu.getShopId(), "PRODUCT_FREEZE", reason.trim(), spuId);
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
        // 解冻严格恢复冻结前状态：待复核回队列，在售才回在售
        riskService.restoreProduct(spuId);
        ProductSpu restored = productMapper.findSpuByIdFresh(spuId);
        productMapper.insertReview(reviewRecord(spuId, "UNFREEZE", reason));
        String message = restored != null && "PENDING_REVIEW".equals(restored.getStatus())
                ? "「" + spu.getName() + "」已回到待审核队列，复核通过前不可购买。"
                : restored != null && "ON_SALE".equals(restored.getStatus())
                    ? "「" + spu.getName() + "」已恢复到冻结前状态，当前正常销售。"
                    : "「" + spu.getName() + "」已恢复到冻结前状态。";
        riskService.notifyShop(spu.getShopId(), "商品已解冻", message, "PRODUCT", spuId);
        auditService.record("PRODUCT_UNFREEZE", "PRODUCT", spuId, "reason=" + reason, WebUtils.currentIp());
        return restored;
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
        // 公开列表/详情绝不返回数字文件存储标识，买家只能通过订单鉴权下载
        for (ProductSpu item : list) item.setVirtualFileUrl(null);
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
        spu.setVirtualFileUrl(null);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("spu", spu);
        List<ProductSku> skus = productMapper.listSkusBySpu(spuId);
        List<Map<String, Object>> skuViews = new ArrayList<>();
        boolean cardKey = "VIRTUAL".equals(spu.getProductType())
                && ("CARD_KEY".equals(spu.getVirtualDeliveryType()) || "REDEEM_CODE".equals(spu.getVirtualDeliveryType()));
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
            spu.setMembershipDays(null);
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
            spu.setAutoDelivery(true); // 虚拟商品统一支付后自动交付，不再提供无效开关
            spu.setVirtualFileUrl(blankToNull(req.getVirtualFileUrl()));
            spu.setMembershipDays("MEMBERSHIP".equals(delivery)
                    ? (req.getMembershipDays() == null ? 30 : Math.max(1, Math.min(req.getMembershipDays(), 3650)))
                    : null);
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
     * 发布即审核：
     * - 硬性异常（敏感词、主图缺失、0.01 元、超高价、缺运费模板、违规限制）直接拦截进异常清单；
     * - 新商家前 N 件实体商品、敏感类目、高价商品、虚拟卡密首件进人工；
     * - 其余由系统自动上架，不再让商家“提交审核→通过→再上架”。
     */
    private void runMachineReview(ProductSpu spu, Shop shop) {
        if (spu == null) return;
        String block = machineBlockReason(spu);
        boolean listingLimitBlock = false;
        if (block == null && shop.getListingLimit() != null) {
            Integer onSale = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM product_spu WHERE shop_id = ? AND status = 'ON_SALE' AND id <> ?",
                    Integer.class, shop.getId(), spu.getId());
            if (onSale != null && onSale >= shop.getListingLimit()) {
                block = "店铺违规限制在售 " + shop.getListingLimit() + " 件，暂不能继续上架，可提交申诉";
                listingLimitBlock = true;
            }
        }
        if (block != null) {
            productMapper.updateSpuStatus(spu.getId(), "REJECTED", false, block);
            productMapper.insertReview(systemReviewRecord(spu.getId(), "AUTO_REJECT", block));
            riskService.recordException("PRODUCT_BLOCK", "HIGH", "商品发布被机器拦截",
                    "商品「" + spu.getName() + "」：" + block, "PRODUCT", spu.getId(), shop.getId());
            if (!listingLimitBlock) {
                riskService.recordViolation(shop.getId(), "PRODUCT_BLOCK", block, spu.getId());
            }
            riskService.notifyShop(shop.getId(), "商品发布被拦截",
                    "「" + spu.getName() + "」未发布：" + block + "。修改后可重新提交，或到商家端提交申诉。",
                    "PRODUCT", spu.getId());
            return;
        }
        Integer duplicate = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM product_spu
                WHERE shop_id = ? AND id <> ? AND status <> 'DRAFT'
                  AND (name = ? OR (main_image IS NOT NULL AND main_image = ?))
                """, Integer.class, shop.getId(), spu.getId(), spu.getName(), spu.getMainImage());
        if (duplicate != null && duplicate > 0) {
            riskService.recordException("PRODUCT_DUPLICATE", "LOW", "同店商品标题或主图重复",
                    "商品「" + spu.getName() + "」与店内已有商品标题或主图高度重复，建议合并，避免重复铺货。",
                    "PRODUCT", spu.getId(), shop.getId());
        }

        String manualReason = manualReviewReason(spu, shop);
        if (manualReason != null) {
            productMapper.updateSpuStatus(spu.getId(), "PENDING_REVIEW", false, manualReason);
            productMapper.insertReview(systemReviewRecord(spu.getId(), "SUBMIT", "转人工审核：" + manualReason));
            riskService.notifyShop(shop.getId(), "商品已提交，等待人工复核",
                    "「" + spu.getName() + "」暂不可售：" + manualReason + "。复核通过后会自动上架，无需再次提交。",
                    "PRODUCT", spu.getId());
            return;
        }
        try {
            checkPublishable(spu);
        } catch (BusinessException e) {
            // 缺卡密、运费模板停用等属于商家可自助修复的问题，直接退回，不占人工审核队列
            productMapper.updateSpuStatus(spu.getId(), "REJECTED", false, e.getMessage());
            productMapper.insertReview(systemReviewRecord(spu.getId(), "AUTO_REJECT", e.getMessage()));
            riskService.notifyShop(shop.getId(), "商品需先修复后重新发布",
                    "「" + spu.getName() + "」未上架：" + e.getMessage() + "。请在商家端补全/修复后重新提交，不需要等待人工。",
                    "PRODUCT", spu.getId());
            return;
        }
        productMapper.updateSpuStatus(spu.getId(), "ON_SALE", true, null);
        productMapper.markOnSale(spu.getId());
        if (spu.getDescription() == null || spu.getDescription().trim().length() < 20) {
            riskService.recordException("PRODUCT_CONTENT_INCOMPLETE", "LOW", "商品描述过短待抽检",
                    "商品「" + spu.getName() + "」已自动上架，但描述少于 20 字，请抽检商品信息完整性。",
                    "PRODUCT", spu.getId(), shop.getId());
        }
        String reason = "机器审核通过：标题/主图/价格/类目检查正常，系统自动上架";
        productMapper.insertReview(systemReviewRecord(spu.getId(), "AUTO_APPROVE", reason));
        auditService.record("PRODUCT_AUTO_APPROVE", "PRODUCT", spu.getId(),
                "shopId=" + shop.getId() + ", reason=" + reason, WebUtils.currentIp(),
                "status=" + spu.getStatus(), "status=ON_SALE");
        boolean virtualProduct = "VIRTUAL".equals(spu.getProductType());
        int approved = virtualProduct
                ? productMapper.countApprovedVirtualByShop(shop.getId())
                : productMapper.countApprovedByShop(shop.getId());
        int threshold = virtualProduct ? 1 : platformConfigService.getInt(PlatformConfigService.PRODUCT_AUTO_REVIEW_MIN_APPROVED, 3);
        if (approved < threshold || !autoEligible(shop, spu)) {
            riskService.recordException("PRODUCT_SPOT_CHECK", "LOW", "新商家商品自动上架待抽检",
                    "商品「" + spu.getName() + "」已自动上架，属于新商家前 " + threshold + " 件，请抽检标题、主图与实物一致性。",
                    "PRODUCT", spu.getId(), shop.getId());
        }
        riskService.notifyShop(shop.getId(), "商品已自动上架",
                "「" + spu.getName() + "」已通过机器审核并直接上架，无需再点“上架”。", "PRODUCT", spu.getId());
    }

    private void requireShopOpen(Long shopId) {
        Shop shop = shopMapper.findById(shopId);
        if (shop == null) throw new BusinessException("店铺不存在");
        if (!"OPEN".equals(shop.getStatus())) {
            throw new BusinessException("店铺当前状态为「" + shop.getStatus() + "」，暂停/关闭期间不能编辑或上架商品");
        }
    }

    private void requireEditPriceWithinManualLine(ProductRequest req) {
        BigDecimal max = BigDecimal.ZERO;
        if (req.getSkus() != null) {
            for (ProductRequest.SkuItem sku : req.getSkus()) {
                if (sku.getPrice() != null && sku.getPrice().compareTo(max) > 0) max = sku.getPrice();
            }
        }
        if (max.compareTo(platformConfigService.getDecimal(PlatformConfigService.PRODUCT_HARD_MAX_PRICE, "20000")) > 0) {
            throw new BusinessException("销售价超过平台上限 " + platformConfigService.getDecimal(PlatformConfigService.PRODUCT_HARD_MAX_PRICE, "20000").toPlainString() + " 元，修改未保存");
        }
        if (max.compareTo(platformConfigService.getDecimal(PlatformConfigService.PRODUCT_MANUAL_REVIEW_MAX_PRICE, "2000")) > 0) {
            throw new BusinessException("销售价 " + max.toPlainString() + " 元超过人工复核线 ¥"
                    + platformConfigService.getDecimal(PlatformConfigService.PRODUCT_MANUAL_REVIEW_MAX_PRICE, "2000").toPlainString() + "，已拦截且未保存；请下调价格后重试");
        }
    }

    private String requestManualReason(ProductRequest req, Shop shop) {
        if (req.getCategoryId() != null && sensitiveCategory(req.getCategoryId())) return "敏感类目需人工审核";
        if ("VIRTUAL".equals(req.getProductType())
                && productMapper.countApprovedVirtualByShop(shop.getId()) < 1) {
            return "虚拟商品（卡密/兑换码/会员/数字文件）首次上架需人工严审";
        }
        // 高风险经营词已并入数据库敏感词库，统一由 sensitiveHit 拦截，不再保留代码内第二份词表
        return null;
    }

    private String machineBlockReason(ProductSpu spu) {
        if (spu.getName() == null || spu.getName().trim().length() < 2) return "商品名称过短";
        if (spu.getMainImage() == null || spu.getMainImage().isBlank() || spu.getMainImage().contains("[object")) {
            return "缺少商品主图";
        }
        if (spu.getCategoryId() == null) return "缺少商品分类";
        String hit = riskService.sensitiveHit(spu.getName(), spu.getSubtitle(), spu.getDescription());
        if (hit != null) return "标题、副标题或描述包含敏感词「" + hit + "」";
        if ("PHYSICAL".equals(spu.getProductType()) && spu.getFreightTemplateId() == null) {
            return "实体商品未选择运费模板";
        }
        if ("DIGITAL_FILE".equals(spu.getVirtualDeliveryType())
                && (spu.getVirtualFileUrl() == null || spu.getVirtualFileUrl().isBlank())) {
            return "数字文件商品未上传交付文件";
        }
        if ("MEMBERSHIP".equals(spu.getVirtualDeliveryType())
                && (spu.getMembershipDays() == null || spu.getMembershipDays() <= 0)) {
            return "会员权益商品未填写有效天数";
        }
        if ("VIRTUAL".equals(spu.getProductType())
                && ("CARD_KEY".equals(spu.getVirtualDeliveryType()) || "REDEEM_CODE".equals(spu.getVirtualDeliveryType()))
                && !hasAvailableCardStock(spu.getId())) {
            return "卡密/兑换码商品未导入可用库存";
        }
        List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId()).stream()
                .filter(s -> "ACTIVE".equals(s.getStatus())).toList();
        if (skus.isEmpty()) return "至少需要一个启用中的 SKU";
        for (ProductSku sku : skus) {
            if (sku.getPrice() == null || sku.getPrice().compareTo(MIN_ALLOWED_PRICE) <= 0) {
                return "销售价必须大于 0.01 元，当前为 " + (sku.getPrice() == null ? "空" : sku.getPrice());
            }
            if (sku.getPrice().compareTo(platformConfigService.getDecimal(PlatformConfigService.PRODUCT_HARD_MAX_PRICE, "20000")) > 0) {
                return "销售价超过平台上限 " + platformConfigService.getDecimal(PlatformConfigService.PRODUCT_HARD_MAX_PRICE, "20000").toPlainString() + " 元";
            }
        }
        return null;
    }

    private String manualReviewReason(ProductSpu spu, Shop shop) {
        boolean virtual = "VIRTUAL".equals(spu.getProductType());
        int approved = virtual
                ? productMapper.countApprovedVirtualByShop(shop.getId())
                : productMapper.countApprovedByShop(shop.getId());
        if (virtual && approved < 1) return "虚拟商品（卡密/兑换码/会员/数字文件）首次上架需人工严审";
        // 新商家前 N 件不再卡上架：先自动上架，同步进异常清单做事后抽检
        BigDecimal maxPrice = productMapper.listSkusBySpu(spu.getId()).stream()
                .filter(s -> "ACTIVE".equals(s.getStatus()) && s.getPrice() != null)
                .map(ProductSku::getPrice).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        if (maxPrice.compareTo(platformConfigService.getDecimal(PlatformConfigService.PRODUCT_MANUAL_REVIEW_MAX_PRICE, "2000")) > 0) {
            return "高价商品（" + maxPrice.toPlainString() + " 元）需人工复核";
        }
        if (sensitiveCategory(spu.getCategoryId())) return "敏感类目需人工审核";
        return null;
    }

    /** 观察期：件数、天数、高价线统一读 system_config；虚拟商品首件通过满观察期即可 */
    private boolean autoEligible(Shop shop, ProductSpu spu) {
        if (shop == null) return false;
        if (Boolean.TRUE.equals(shop.getAutoReviewEnabled())) return true;
        int approved = productMapper.countApprovedByShop(shop.getId());
        boolean virtual = spu != null && "VIRTUAL".equals(spu.getProductType());
        if (virtual) approved = productMapper.countApprovedVirtualByShop(shop.getId());
        if (virtual ? approved < 1 : approved < platformConfigService.getInt(PlatformConfigService.PRODUCT_AUTO_REVIEW_MIN_APPROVED, 3)) return false;
        LocalDateTime start = shop.getObservationStartedAt() != null
                ? shop.getObservationStartedAt() : shop.getCreatedAt();
        if (start == null || start.isAfter(LocalDateTime.now().minusDays(platformConfigService.getInt(PlatformConfigService.PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS, 7)))) {
            return false;
        }
        if (productMapper.countRecentRiskByShop(shop.getId()) > 0) return false;
        Integer disputes = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM aftersale
                WHERE shop_id = ? AND created_at >= DATE_SUB(NOW(), INTERVAL ? DAY)
                  AND status IN ('PENDING','WAIT_RETURN','RETURNED','PLATFORM')
                """, Integer.class, shop.getId(), platformConfigService.getInt(PlatformConfigService.PRODUCT_AUTO_REVIEW_OBSERVATION_DAYS, 7));
        if (disputes != null && disputes > 0) {
            jdbcTemplate.update("UPDATE shop SET observation_started_at = NOW() WHERE id = ?", shop.getId());
            return false;
        }
        if (!virtual) {
            jdbcTemplate.update("UPDATE shop SET auto_review_enabled = 1 WHERE id = ?", shop.getId());
        }
        return true;
    }

    private boolean autoEligible(Shop shop) {
        return autoEligible(shop, null);
    }

    private boolean sensitiveCategory(Long categoryId) {
        if (categoryId == null) return false;
        Long cursor = categoryId;
        for (int depth = 0; depth < 12 && cursor != null && cursor > 0; depth++) {
            String name = productMapper.findCategoryName(cursor);
            if (name == null) break;
            // 类目敏感判定同样以数据库词库为准，避免第三份写死词表
            if (riskService.sensitiveHit(name) != null) return true;
            cursor = jdbcTemplate.query("SELECT parent_id FROM product_category WHERE id = ?",
                    rs -> rs.next() ? (rs.getObject(1) == null ? null : rs.getLong(1)) : null, cursor);
        }
        return false;
    }

    private boolean importantChanged(ProductSpu spu, ProductRequest req) {
        if (!Objects.equals(spu.getName(), req.getName() == null ? null : req.getName().trim())) return true;
        if (!Objects.equals(nullToEmpty(spu.getSubtitle()), nullToEmpty(req.getSubtitle()))) return true;
        if (!Objects.equals(nullToEmpty(spu.getDescription()), nullToEmpty(req.getDescription()))) return true;
        if (!Objects.equals(nullToEmpty(spu.getMainImage()), nullToEmpty(req.getMainImage()))) return true;
        if (!Objects.equals(spu.getCategoryId(), req.getCategoryId())) return true;
        if (!Objects.equals(spu.getBrandId(), req.getBrandId())) return true;
        if (!Objects.equals(nullToEmpty(spu.getProductType()), nullToEmpty(req.getProductType()))) return true;
        if (!Objects.equals(normalizeDelivery(spu.getVirtualDeliveryType()), normalizeDelivery(req.getVirtualDeliveryType()))) return true;
        if (!Objects.equals(spu.getMembershipDays(), req.getMembershipDays())) return true;
        if (!Objects.equals(nullToEmpty(spu.getVirtualFileUrl()), nullToEmpty(req.getVirtualFileUrl()))) return true;
        if (!Objects.equals(spu.getFreightTemplateId(), req.getFreightTemplateId())) return true;
        List<String> oldImages = parseImages(spu.getImages());
        List<String> newImages = req.getImages() == null ? List.of() : req.getImages();
        if (!Objects.equals(oldImages, newImages)) return true;
        return skuMaterialChanged(spu.getId(), req.getSkus());
    }

    private boolean skuMaterialChanged(Long spuId, List<ProductRequest.SkuItem> requested) {
        List<ProductSku> existing = productMapper.listSkusBySpu(spuId).stream()
                .filter(s -> !"DELETED".equals(s.getStatus())).toList();
        if (requested == null || requested.isEmpty()) return !existing.isEmpty();
        Map<Long, ProductSku> oldById = new LinkedHashMap<>();
        for (ProductSku sku : existing) oldById.put(sku.getId(), sku);
        for (ProductRequest.SkuItem req : requested) {
            if (req.getId() == null) return true;
            ProductSku old = oldById.remove(req.getId());
            if (old == null) return true;
            if (!sameAmount(old.getPrice(), req.getPrice())) return true;
            if (!sameAmount(old.getOriginalPrice(), req.getOriginalPrice())) return true;
            if (!Objects.equals(nullToEmpty(old.getImageUrl()), nullToEmpty(req.getImageUrl()))) return true;
            if (!Objects.equals(nullToEmpty(old.getSkuCode()), nullToEmpty(req.getSkuCode()))) return true;
            if (!Objects.equals(normalizeSpec(old.getSpecJson()), normalizeSpec(req.getSpec()))) return true;
        }
        return !oldById.isEmpty();
    }

    private boolean sameAmount(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.compareTo(b) == 0;
    }

    private String normalizeSpec(Object spec) {
        if (spec == null) return "{}";
        try {
            return spec instanceof String ? objectMapper.readTree(String.valueOf(spec)).toString()
                    : objectMapper.writeValueAsString(spec);
        } catch (Exception e) {
            return String.valueOf(spec);
        }
    }

    private String normalizeDelivery(String type) {
        return type == null || type.isBlank() || "NONE".equalsIgnoreCase(type) ? "NONE" : type.trim().toUpperCase();
    }
    private String revisionBlockReason(ProductRequest req) {
        if (req.getName() == null || req.getName().trim().length() < 2) return "商品名称过短";
        String mainImage = req.getMainImage() == null || req.getMainImage().isBlank()
                ? (req.getImages() == null || req.getImages().isEmpty() ? null : req.getImages().get(0))
                : req.getMainImage();
        if (mainImage == null || mainImage.contains("[object")) return "缺少商品主图";
        String hit = riskService.sensitiveHit(req.getName(), req.getSubtitle(), req.getDescription());
        if (hit != null) return "包含敏感词「" + hit + "」";
        return null;
    }

    private Long insertRevision(Long spuId, Long shopId, Long userId, ProductRequest req) {
        List<String> images = req.getImages() == null ? List.of() : req.getImages();
        ProductSpu old = productMapper.findSpuById(spuId);
        // 旧版快照必须在创建占位 SKU 之前生成，否则对比弹窗会把新卡密 SKU 误算进旧版
        String oldSnapshot = toJson(revisionOldSnapshot(old));
        ensureRevisionSkuIds(spuId, req);
        String newPayload = toJson(req);
        jdbcTemplate.update("""
                INSERT INTO product_revision(spu_id, shop_id, new_name, new_subtitle, new_main_image,
                                             new_images, new_category_id, new_brand_id, status, submitted_by,
                                             old_snapshot, new_payload)
                VALUES(?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?)
                """, spuId, shopId, req.getName().trim(), blankToNull(req.getSubtitle()),
                effectiveMainImage(req.getMainImage(), images), toJson(images),
                req.getCategoryId(), req.getBrandId(), userId, oldSnapshot, newPayload);
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        // 同一商品只保留最新一条待审改版，旧待审自动作废
        jdbcTemplate.update("""
                UPDATE product_revision SET status = 'SUPERSEDED', reviewed_at = NOW()
                WHERE spu_id = ? AND id <> ? AND status = 'PENDING'
                """, spuId, id);
        return id;
    }

    /**
     * 实物改卡密/兑换码时，改版 payload 里可能包含尚无 id 的新 SKU。
     * 先落一个停用占位 SKU 并把 id 写回 payload，商家才能把卡密导入到具体 SKU；
     * 审核通过后 syncSkus 会把它启用，旧的实物 SKU 自动停用。
     */
    private void ensureRevisionSkuIds(Long spuId, ProductRequest req) {
        String type = req.getProductType() == null ? "PHYSICAL" : req.getProductType().trim().toUpperCase();
        String delivery = normalizeDelivery(req.getVirtualDeliveryType());
        if (!"VIRTUAL".equals(type) || (!"CARD_KEY".equals(delivery) && !"REDEEM_CODE".equals(delivery))) return;
        if (req.getSkus() == null || req.getSkus().isEmpty()) return;
        List<ProductSku> existing = productMapper.listSkusBySpu(spuId);
        for (ProductRequest.SkuItem item : req.getSkus()) {
            if (item.getId() != null || item.getSkuCode() == null || item.getSkuCode().isBlank()) continue;
            String code = item.getSkuCode().trim();
            ProductSku old = existing.stream()
                    .filter(s -> code.equals(s.getSkuCode()) && !"DELETED".equals(s.getStatus()))
                    .findFirst().orElse(null);
            if (old != null) {
                item.setId(old.getId());
                continue;
            }
            ProductSku sku = new ProductSku();
            sku.setSpuId(spuId);
            sku.setSkuCode(code);
            sku.setSpecJson(toJson(item.getSpec() == null ? Map.of() : item.getSpec()));
            sku.setPrice(item.getPrice());
            sku.setOriginalPrice(item.getOriginalPrice());
            sku.setImageUrl(blankToNull(item.getImageUrl()));
            sku.setStatus("DISABLED");
            productMapper.insertSku(sku);
            item.setId(sku.getId());
            existing.add(sku);
        }
    }

    private Map<String, Object> revisionOldSnapshot(ProductSpu spu) {
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("name", spu.getName());
        old.put("subtitle", spu.getSubtitle());
        old.put("mainImage", spu.getMainImage());
        old.put("images", parseImages(spu.getImages()));
        old.put("description", spu.getDescription());
        old.put("productType", spu.getProductType());
        old.put("virtualDeliveryType", normalizeDelivery(spu.getVirtualDeliveryType()));
        old.put("membershipDays", spu.getMembershipDays());
        old.put("virtualFileUrl", spu.getVirtualFileUrl());
        old.put("categoryId", spu.getCategoryId());
        old.put("brandId", spu.getBrandId());
        old.put("freightTemplateId", spu.getFreightTemplateId());
        List<Map<String, Object>> skus = new ArrayList<>();
        for (ProductSku sku : productMapper.listSkusBySpu(spu.getId())) {
            if ("DELETED".equals(sku.getStatus())) continue;
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", sku.getId());
            s.put("skuCode", sku.getSkuCode());
            s.put("spec", parseSpec(sku.getSpecJson()));
            s.put("price", sku.getPrice());
            s.put("originalPrice", sku.getOriginalPrice());
            s.put("imageUrl", sku.getImageUrl());
            skus.add(s);
        }
        old.put("skus", skus);
        return old;
    }
    /** 改版主图为空时统一回退图集第一张，避免上架后无主图 */
    private String effectiveMainImage(String mainImage, List<String> images) {
        if (mainImage != null && !mainImage.isBlank() && !mainImage.contains("[object")) return mainImage;
        if (images != null) {
            for (String img : images) {
                if (img != null && !img.isBlank()) return img;
            }
        }
        return null;
    }

    public Map<String, Object> latestRevision(Long spuId) {
        return latestRevision(spuId, false);
    }

    /** 只返回仍待审核的改版，已通过/已驳回/被覆盖的记录不再出现在审核入口。 */
    public Map<String, Object> latestPendingRevision(Long spuId) {
        return latestRevision(spuId, true);
    }

    private Map<String, Object> latestRevision(Long spuId, boolean pendingOnly) {
        String sql = """
                SELECT id, new_name AS newName, new_subtitle AS newSubtitle, new_main_image AS newMainImage,
                       new_images AS newImages, new_category_id AS newCategoryId, new_brand_id AS newBrandId,
                       status, reason, created_at AS createdAt, old_snapshot, new_payload
                FROM product_revision WHERE spu_id = ?
                """ + (pendingOnly ? " AND status = 'PENDING'" : "") + " ORDER BY id DESC LIMIT 1";
        List<Map<String, Object>> list = jdbcTemplate.queryForList(sql, spuId);
        if (list.isEmpty()) return null;
        Map<String, Object> rev = new LinkedHashMap<>(list.get(0));
        ProductSpu spu = productMapper.findSpuById(spuId);
        Map<String, Object> old = parseJsonMap(rev.get("old_snapshot"));
        if (old.isEmpty()) old = revisionOldSnapshot(spu);
        Map<String, Object> neu = parseJsonMap(rev.get("new_payload"));
        if (neu.isEmpty()) {
            neu = new LinkedHashMap<>();
            neu.put("name", rev.get("newName"));
            neu.put("subtitle", rev.get("newSubtitle"));
            neu.put("mainImage", rev.get("newMainImage"));
            neu.put("images", parseImages(rev.get("newImages") == null ? null : String.valueOf(rev.get("newImages"))));
            neu.put("categoryId", rev.get("newCategoryId"));
            neu.put("brandId", rev.get("newBrandId"));
            neu.put("productType", spu == null ? null : spu.getProductType());
            neu.put("virtualDeliveryType", spu == null ? null : spu.getVirtualDeliveryType());
            neu.put("description", spu == null ? null : spu.getDescription());
            neu.put("skus", old.get("skus"));
        }
        rev.put("old", old);
        rev.put("new", neu);
        rev.put("oldPriceText", priceText(old.get("skus")));
        rev.put("newPriceText", priceText(neu.get("skus")));
        rev.put("changes", revisionChanges(old, neu));
        rev.put("name", rev.get("newName"));
        rev.put("subtitle", rev.get("newSubtitle"));
        rev.put("mainImage", rev.get("newMainImage"));
        rev.put("categoryId", rev.get("newCategoryId"));
        rev.put("brandId", rev.get("newBrandId"));
        rev.remove("old_snapshot");
        rev.remove("new_payload");
        return rev;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonMap(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) return new LinkedHashMap<>();
        try {
            return objectMapper.readValue(String.valueOf(raw), new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String priceText(Object skusObj) {
        if (!(skusObj instanceof List<?> skus) || skus.isEmpty()) return "-";
        BigDecimal min = null, max = null;
        for (Object obj : skus) {
            if (!(obj instanceof Map<?, ?> sku) || sku.get("price") == null) continue;
            BigDecimal price = new BigDecimal(String.valueOf(sku.get("price")));
            min = min == null || price.compareTo(min) < 0 ? price : min;
            max = max == null || price.compareTo(max) > 0 ? price : max;
        }
        if (min == null) return "-";
        return min.compareTo(max) == 0 ? "¥" + min.toPlainString() : "¥" + min.toPlainString() + " ~ ¥" + max.toPlainString();
    }

    private List<String> revisionChanges(Map<String, Object> old, Map<String, Object> neu) {
        List<String> changed = new ArrayList<>();
        String[] keys = {"name", "subtitle", "description", "mainImage", "productType",
                "virtualDeliveryType", "membershipDays", "categoryId", "brandId", "freightTemplateId"};
        for (String key : keys) {
            if (!Objects.equals(String.valueOf(old.get(key)), String.valueOf(neu.get(key)))) changed.add(key);
        }
        if (!Objects.equals(String.valueOf(old.get("images")), String.valueOf(neu.get("images")))) changed.add("images");
        if (!Objects.equals(String.valueOf(old.get("skus")), String.valueOf(neu.get("skus")))) changed.add("skus");
        return changed;
    }

    @Transactional
    public void reviewRevision(Long adminId, Long spuId, boolean approve, String reason) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM product_revision WHERE spu_id = ? AND status = 'PENDING' ORDER BY id DESC LIMIT 1", spuId);
        if (rows.isEmpty()) {
            Integer any = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM product_revision WHERE spu_id = ?", Integer.class, spuId);
            if (any != null && any > 0) {
                throw new BusinessException(409, "该商品的改版已处理或已被新改版覆盖，不能重复通过/驳回");
            }
            throw new BusinessException("该商品没有待审核的改版");
        }
        Map<String, Object> r = rows.get(0);
        Long revId = ((Number) r.get("id")).longValue();
        if (approve) {
            ProductSpu spu = productMapper.findSpuById(spuId);
            if (spu == null) throw new BusinessException("商品不存在");
            String payload = r.get("new_payload") == null ? null : String.valueOf(r.get("new_payload"));
            if (payload != null && !payload.isBlank()) {
                ProductRequest req;
                try {
                    req = objectMapper.readValue(payload, ProductRequest.class);
                } catch (Exception e) {
                    throw new BusinessException("改版内容解析失败，请驳回后让商家重新提交");
                }
                if (!virtualCardStockAvailable(req, spuId)) {
                    throw new BusinessException("卡密/兑换码库存为空，不能通过改版审核；商家可在商品行「卡密/兑换码」入口给待审 SKU 补库存后再通过");
                }
                applyRequest(spu, req);
                validateSkus(req, new HashSet<>());
                productMapper.updateSpu(spu);
                syncSkus(spuId, req);
                productMapper.updateSpuStatus(spuId, "ON_SALE", true, null);
            } else {
                String newImages = r.get("new_images") == null ? null : String.valueOf(r.get("new_images"));
                String newMain = effectiveMainImage(r.get("new_main_image") == null ? null : String.valueOf(r.get("new_main_image")),
                        parseImages(newImages));
                jdbcTemplate.update("""
                        UPDATE product_spu SET name = ?, subtitle = ?, main_image = ?, images = ?,
                               category_id = ?, brand_id = ?, updated_at = NOW()
                        WHERE id = ?
                        """, r.get("new_name"), r.get("new_subtitle"), newMain,
                        newImages, r.get("new_category_id"), r.get("new_brand_id"), spuId);
            }
            int changed = jdbcTemplate.update("""
                    UPDATE product_revision SET status = 'APPROVED', reason = ?, reviewed_by = ?, reviewed_at = NOW()
                    WHERE id = ? AND status = 'PENDING'
                    """, reason, adminId, revId);
            if (changed != 1) throw new BusinessException(409, "该改版已被其他管理员处理，请刷新后重试");
            productMapper.insertReview(reviewRecord(spuId, "REVISION_APPROVE", reason));
            riskService.notifyShop(spu.getShopId(), "商品改版已通过", "新版已切换生效，前台、商家列表和后台已同步，商品全程未下架。", "PRODUCT", spuId);
        } else {
            if (reason == null || reason.isBlank()) throw new BusinessException("驳回改版必须填写原因");
            int changed = jdbcTemplate.update("""
                    UPDATE product_revision SET status = 'REJECTED', reason = ?, reviewed_by = ?, reviewed_at = NOW()
                    WHERE id = ? AND status = 'PENDING'
                    """, reason, adminId, revId);
            if (changed != 1) throw new BusinessException(409, "该改版已被其他管理员处理，请刷新后重试");
            Long shopId = jdbcTemplate.queryForObject("SELECT shop_id FROM product_spu WHERE id = ?", Long.class, spuId);
            riskService.notifyShop(shopId, "商品改版未通过", "改版原因：" + reason + "，旧版继续销售。", "PRODUCT", spuId);
        }
    }

    private boolean virtualCardStockAvailable(ProductRequest req, Long spuId) {
        String type = req.getProductType() == null ? "PHYSICAL" : req.getProductType().trim().toUpperCase();
        String delivery = normalizeDelivery(req.getVirtualDeliveryType());
        if (!"VIRTUAL".equals(type) || (!"CARD_KEY".equals(delivery) && !"REDEEM_CODE".equals(delivery))) {
            return true;
        }
        if (req.getSkus() == null || req.getSkus().isEmpty()) return false;
        for (ProductRequest.SkuItem sku : req.getSkus()) {
            Long skuId = sku.getId();
            if (skuId == null && sku.getSkuCode() != null && !sku.getSkuCode().isBlank()) {
                ProductSku byCode = productMapper.findSkuByCode(spuId, sku.getSkuCode().trim(), -1L);
                skuId = byCode == null ? null : byCode.getId();
            }
            if (skuId != null && cardKeyMapper.countBySkuAndStatus(skuId, "AVAILABLE") > 0) {
                return true;
            }
        }
        return false;
    }
    private void applyFullRevision(Long spuId, ProductRequest req) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) throw new BusinessException("商品不存在");
        applyRequest(spu, req);
        validateSkus(req, new HashSet<>());
        productMapper.updateSpu(spu);
        syncSkus(spuId, req);
        productMapper.updateSpuStatus(spuId, "ON_SALE", true, null);
    }

    private void syncSkus(Long spuId, ProductRequest req) {
        List<ProductSku> existing = productMapper.listSkusBySpu(spuId);
        Map<Long, ProductSku> existingMap = new LinkedHashMap<>();
        for (ProductSku s : existing) {
            existingMap.put(s.getId(), s);
        }
        Set<Long> keptIds = new HashSet<>();
        for (ProductRequest.SkuItem item : req.getSkus()) {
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
                if (dup != null) throw new BusinessException("SKU 编码重复：" + item.getSkuCode());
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
                if (dup != null) throw new BusinessException("SKU 编码重复：" + item.getSkuCode());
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
                if (stock < 0) throw new BusinessException("初始库存不能为负数");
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
        if (activeCount == 0) throw new BusinessException("至少需要保留一个启用中的 SKU");
    }

    private boolean hasAvailableCardStock(Long spuId) {
        for (ProductSku sku : productMapper.listSkusBySpu(spuId)) {
            if ("ACTIVE".equals(sku.getStatus())
                    && cardKeyMapper.countBySkuAndStatus(sku.getId(), "AVAILABLE") > 0) {
                return true;
            }
        }
        return false;
    }
    private void checkPublishable(ProductSpu spu) {
        if ("PHYSICAL".equals(spu.getProductType())) {
            if (spu.getFreightTemplateId() == null) {
                throw new BusinessException("实体商品未配置运费模板，不能上架");
            }
            freightService.requireActiveTemplate(spu.getShopId(), spu.getFreightTemplateId());
        } else if ("CARD_KEY".equals(spu.getVirtualDeliveryType()) || "REDEEM_CODE".equals(spu.getVirtualDeliveryType())) {
            List<ProductSku> skus = productMapper.listSkusBySpu(spu.getId());
            boolean any = false;
            for (ProductSku sku : skus) {
                if ("ACTIVE".equals(sku.getStatus())
                        && cardKeyMapper.countBySkuAndStatus(sku.getId(), "AVAILABLE") > 0) {
                    any = true;
                }
            }
            if (!any) {
                throw new BusinessException("卡密/兑换码商品至少需要导入可用库存后才能上架");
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
        boolean cardKey = "VIRTUAL".equals(spu.getProductType())
                && ("CARD_KEY".equals(spu.getVirtualDeliveryType()) || "REDEEM_CODE".equals(spu.getVirtualDeliveryType()));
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
        detail.put("pendingRevision", latestPendingRevision(spu.getId()));
        detail.put("latestRevision", latestRevision(spu.getId()));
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

    private String nullToEmpty(String v) {
        return v == null ? "" : v;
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
