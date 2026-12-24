package com.miaomiao.catalog.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.catalog.entity.ProductBrand;
import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.mapper.BrandMapper;
import com.miaomiao.catalog.mapper.CategoryMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.WebUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final CategoryMapper categoryMapper;
    private final BrandMapper brandMapper;
    private final AuditService auditService;
    private final JdbcTemplate jdbc;

    // ------------------------------------------------------------------
    // 分类
    // ------------------------------------------------------------------

    public List<ProductCategory> categoryTree(boolean onlyActive) {
        List<ProductCategory> all = categoryMapper.findAll();
        Map<Long, ProductCategory> map = new LinkedHashMap<>();
        for (ProductCategory c : all) {
            c.setChildren(new ArrayList<>());
            if (onlyActive && !"ACTIVE".equals(c.getStatus())) {
                continue;
            }
            map.put(c.getId(), c);
        }
        List<ProductCategory> roots = new ArrayList<>();
        for (ProductCategory c : map.values()) {
            if (c.getParentId() == 0 || !map.containsKey(c.getParentId())) {
                if (c.getParentId() == 0) {
                    roots.add(c);
                }
            } else {
                map.get(c.getParentId()).getChildren().add(c);
            }
        }
        // 后台分类页与管理端也使用与商城同一个商品数口径（在售 + 店铺营业 + 有启用 SKU）
        Map<Long, Long> direct = directOnSaleCounts();
        for (ProductCategory root : roots) fillCategoryCount(root, direct);
        return roots;
    }

    private Map<Long, Long> directOnSaleCounts() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT s.category_id AS category_id, COUNT(*) AS cnt
                FROM product_spu s
                JOIN shop sh ON sh.id = s.shop_id AND sh.status = 'OPEN'
                WHERE s.status = 'ON_SALE'
                  AND EXISTS (SELECT 1 FROM product_sku k WHERE k.spu_id = s.id AND k.status = 'ACTIVE')
                GROUP BY s.category_id
                """);
        Map<Long, Long> direct = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("category_id");
            if (id != null) direct.put(((Number) id).longValue(), ((Number) row.get("cnt")).longValue());
        }
        return direct;
    }

    private int fillCategoryCount(ProductCategory category, Map<Long, Long> direct) {
        int total = direct.getOrDefault(category.getId(), 0L).intValue();
        if (category.getChildren() != null) {
            for (ProductCategory child : category.getChildren()) total += fillCategoryCount(child, direct);
        }
        category.setProductCount((long) total);
        return total;
    }

    /**
     * 商城公开分类树：与首页、商品列表共用同一计数口径。
     * 只统计「在售 + 店铺营业中 + 至少一个启用 SKU」的商品，父分类递归汇总子分类。
     */
    public List<ProductCategory> publicCategoryTree() {
        Map<Long, Long> direct = directOnSaleCounts();
        List<ProductCategory> out = new ArrayList<>();
        for (ProductCategory root : categoryTree(true)) {
            ProductCategory decorated = decorateCategory(root, direct);
            if (decorated != null) out.add(decorated);
        }
        return out;
    }

    private ProductCategory decorateCategory(ProductCategory category, Map<Long, Long> direct) {
        long total = direct.getOrDefault(category.getId(), 0L);
        List<ProductCategory> children = new ArrayList<>();
        if (category.getChildren() != null) {
            for (ProductCategory child : category.getChildren()) {
                ProductCategory decorated = decorateCategory(child, direct);
                if (decorated != null) {
                    children.add(decorated);
                    total += decorated.getProductCount() == null ? 0 : decorated.getProductCount();
                }
            }
        }
        if (total <= 0) return null;
        category.setChildren(children);
        category.setProductCount(total);
        return category;
    }

    public ProductCategory createCategory(ProductCategory req) {
        String name = requireName(req.getName());
        long parentId = req.getParentId() == null ? 0 : req.getParentId();
        int level = 1;
        if (parentId != 0) {
            ProductCategory parent = categoryMapper.findById(parentId);
            if (parent == null) {
                throw new BusinessException("父分类不存在");
            }
            if (parent.getLevel() >= 3) {
                throw new BusinessException("最多支持三级分类");
            }
            level = parent.getLevel() + 1;
        }
        if (categoryMapper.countSameName(parentId, name, -1L) > 0) {
            throw new BusinessException("同级分类下已存在同名分类");
        }
        validateCommission(req.getCommissionRate());
        ProductCategory c = new ProductCategory();
        c.setParentId(parentId);
        c.setName(name);
        c.setLevel(level);
        c.setSort(req.getSort() == null ? 0 : req.getSort());
        c.setIcon(blankToNull(req.getIcon()));
        c.setCommissionRate(req.getCommissionRate());
        c.setStatus("ACTIVE");
        categoryMapper.insert(c);
        auditService.record("CATEGORY_CREATE", "CATEGORY", c.getId(), "name=" + name, WebUtils.currentIp());
        return c;
    }

    public ProductCategory updateCategory(Long id, ProductCategory req) {
        ProductCategory c = categoryMapper.findById(id);
        if (c == null) {
            throw new BusinessException("分类不存在");
        }
        String name = requireName(req.getName());
        if (categoryMapper.countSameName(c.getParentId(), name, id) > 0) {
            throw new BusinessException("同级分类下已存在同名分类");
        }
        validateCommission(req.getCommissionRate());
        c.setName(name);
        c.setSort(req.getSort() == null ? c.getSort() : req.getSort());
        c.setIcon(blankToNull(req.getIcon()));
        c.setCommissionRate(req.getCommissionRate());
        if (req.getStatus() != null) {
            if (!"ACTIVE".equals(req.getStatus()) && !"DISABLED".equals(req.getStatus())) {
                throw new BusinessException("分类状态只能为 ACTIVE 或 DISABLED");
            }
            c.setStatus(req.getStatus());
        }
        categoryMapper.update(c);
        auditService.record("CATEGORY_UPDATE", "CATEGORY", id, "name=" + name, WebUtils.currentIp());
        return categoryMapper.findById(id);
    }

    // ------------------------------------------------------------------
    // 品牌
    // ------------------------------------------------------------------

    public List<ProductBrand> listBrands(boolean onlyActive) {
        return onlyActive ? brandMapper.findActive() : brandMapper.findAll();
    }

    public ProductBrand createBrand(ProductBrand req) {
        String name = requireName(req.getName());
        if (brandMapper.countSameName(name, -1L) > 0) {
            throw new BusinessException("品牌名称已存在");
        }
        ProductBrand b = new ProductBrand();
        b.setName(name);
        b.setLogoUrl(blankToNull(req.getLogoUrl()));
        b.setDescription(blankToNull(req.getDescription()));
        b.setStatus("ACTIVE");
        brandMapper.insert(b);
        auditService.record("BRAND_CREATE", "BRAND", b.getId(), "name=" + name, WebUtils.currentIp());
        return b;
    }

    public ProductBrand updateBrand(Long id, ProductBrand req) {
        ProductBrand b = brandMapper.findById(id);
        if (b == null) {
            throw new BusinessException("品牌不存在");
        }
        String name = requireName(req.getName());
        if (brandMapper.countSameName(name, id) > 0) {
            throw new BusinessException("品牌名称已存在");
        }
        b.setName(name);
        b.setLogoUrl(blankToNull(req.getLogoUrl()));
        b.setDescription(blankToNull(req.getDescription()));
        if (req.getStatus() != null) {
            if (!"ACTIVE".equals(req.getStatus()) && !"DISABLED".equals(req.getStatus())) {
                throw new BusinessException("品牌状态只能为 ACTIVE 或 DISABLED");
            }
            b.setStatus(req.getStatus());
        }
        brandMapper.update(b);
        auditService.record("BRAND_UPDATE", "BRAND", id, "name=" + name, WebUtils.currentIp());
        return brandMapper.findById(id);
    }

    // ------------------------------------------------------------------

    private String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new BusinessException("名称不能为空");
        }
        if (name.trim().length() > 80) {
            throw new BusinessException("名称过长");
        }
        return name.trim();
    }

    private void validateCommission(java.math.BigDecimal rate) {
        if (rate != null && (rate.compareTo(java.math.BigDecimal.ZERO) < 0
                || rate.compareTo(java.math.BigDecimal.ONE) > 0)) {
            throw new BusinessException("佣金比例需在 0 ~ 1 之间");
        }
    }

    private String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}