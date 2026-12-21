package com.miaomiao.catalog.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.catalog.entity.ProductBrand;
import com.miaomiao.catalog.entity.ProductCategory;
import com.miaomiao.catalog.mapper.BrandMapper;
import com.miaomiao.catalog.mapper.CategoryMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.WebUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final CategoryMapper categoryMapper;
    private final BrandMapper brandMapper;
    private final AuditService auditService;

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
        return roots;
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