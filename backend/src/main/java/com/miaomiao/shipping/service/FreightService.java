package com.miaomiao.shipping.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.WebUtils;
import com.miaomiao.shipping.dto.FreightTemplateRequest;
import com.miaomiao.shipping.entity.FreightRule;
import com.miaomiao.shipping.entity.FreightTemplate;
import com.miaomiao.shipping.mapper.FreightMapper;
import com.miaomiao.shop.service.ShopAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FreightService {

    private final FreightMapper freightMapper;
    private final ShopAccessService shopAccess;
    private final AuditService auditService;

    // ------------------------------------------------------------------
    // 模板管理（店铺维度）
    // ------------------------------------------------------------------

    public List<FreightTemplate> listTemplates(Long userId, Long shopId) {
        shopAccess.requireShopAccess(userId, shopId);
        List<FreightTemplate> templates = freightMapper.findTemplatesByShop(shopId);
        for (FreightTemplate t : templates) {
            t.setRules(freightMapper.findRules(t.getId()));
        }
        return templates;
    }

    public FreightTemplate getTemplate(Long userId, Long shopId, Long templateId) {
        shopAccess.requireShopAccess(userId, shopId);
        return requireShopTemplate(shopId, templateId);
    }

    @Transactional
    public FreightTemplate createTemplate(Long userId, Long shopId, FreightTemplateRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        validate(req);
        String name = req.getName().trim();
        if (freightMapper.countSameName(shopId, name, -1L) > 0) {
            throw new BusinessException("本店铺已存在同名运费模板");
        }
        FreightTemplate t = new FreightTemplate();
        t.setShopId(shopId);
        t.setName(name);
        t.setChargeType(req.getChargeType());
        t.setFreeEnabled(Boolean.TRUE.equals(req.getFreeEnabled()));
        t.setFreeAmount(t.getFreeEnabled() ? req.getFreeAmount() : null);
        t.setStatus("ACTIVE");
        freightMapper.insertTemplate(t);
        saveRules(t.getId(), req, name, t.getChargeType());
        auditService.record("FREIGHT_TEMPLATE_CREATE", "FREIGHT_TEMPLATE", t.getId(),
                "shopId=" + shopId + ", name=" + name, WebUtils.currentIp());
        return getTemplate(userId, shopId, t.getId());
    }

    @Transactional
    public FreightTemplate updateTemplate(Long userId, Long shopId, Long templateId, FreightTemplateRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        FreightTemplate t = requireShopTemplate(shopId, templateId);
        validate(req);
        String name = req.getName().trim();
        if (freightMapper.countSameName(shopId, name, templateId) > 0) {
            throw new BusinessException("本店铺已存在同名运费模板");
        }
        t.setName(name);
        t.setChargeType(req.getChargeType());
        t.setFreeEnabled(Boolean.TRUE.equals(req.getFreeEnabled()));
        t.setFreeAmount(t.getFreeEnabled() ? req.getFreeAmount() : null);
        freightMapper.updateTemplate(t);
        freightMapper.deleteRules(templateId);
        saveRules(templateId, req, name, t.getChargeType());
        auditService.record("FREIGHT_TEMPLATE_UPDATE", "FREIGHT_TEMPLATE", templateId,
                "shopId=" + shopId + ", name=" + name, WebUtils.currentIp());
        return getTemplate(userId, shopId, templateId);
    }

    public void disableTemplate(Long userId, Long shopId, Long templateId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        requireShopTemplate(shopId, templateId);
        freightMapper.updateTemplateStatus(templateId, "DISABLED");
        auditService.record("FREIGHT_TEMPLATE_DISABLE", "FREIGHT_TEMPLATE", templateId,
                "shopId=" + shopId, WebUtils.currentIp());
    }

    /** 校验模板存在、属于本店铺且启用（供商品发布使用） */
    public FreightTemplate requireActiveTemplate(Long shopId, Long templateId) {
        FreightTemplate t = requireShopTemplate(shopId, templateId);
        if (!"ACTIVE".equals(t.getStatus())) {
            throw new BusinessException("运费模板已停用");
        }
        t.setRules(freightMapper.findRules(templateId));
        return t;
    }

    private FreightTemplate requireShopTemplate(Long shopId, Long templateId) {
        FreightTemplate t = freightMapper.findTemplateById(templateId);
        if (t == null || !t.getShopId().equals(shopId)) {
            throw new BusinessException("运费模板不存在或不属于当前店铺");
        }
        t.setRules(freightMapper.findRules(templateId));
        return t;
    }

    private void saveRules(Long templateId, FreightTemplateRequest req, String templateName, String chargeType) {
        // 模板名含“包邮”视为全地区无条件包邮，避免“包邮模板首件仍收5元”的自相矛盾
        boolean nameFree = templateName != null && templateName.contains("包邮");
        int sort = 0;
        for (FreightTemplateRequest.RuleItem item : req.getRules()) {
            boolean free = nameFree || Boolean.TRUE.equals(item.getFreeEnabled());
            FreightRule rule = new FreightRule();
            rule.setTemplateId(templateId);
            rule.setRegionCodes(normalizeRegions(item.getRegionCodes()));
            rule.setFirstUnit(item.getFirstUnit());
            rule.setFirstPrice(free ? BigDecimal.ZERO : item.getFirstPrice());
            rule.setAdditionalUnit(item.getAdditionalUnit());
            rule.setAdditionalPrice(free ? BigDecimal.ZERO : item.getAdditionalPrice());
            rule.setFreeEnabled(free);
            rule.setSort(sort++);
            freightMapper.insertRule(rule);
        }
    }

    private void validate(FreightTemplateRequest req) {
        if (Boolean.TRUE.equals(req.getFreeEnabled())) {
            if (req.getFreeAmount() == null || req.getFreeAmount().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("开启满金额包邮时必须填写正确的包邮金额");
            }
        }
        boolean hasDefault = false;
        List<String> seenRegions = new ArrayList<>();
        for (FreightTemplateRequest.RuleItem r : req.getRules()) {
            String regions = normalizeRegions(r.getRegionCodes());
            if ("ALL".equals(regions)) {
                hasDefault = true;
            }
            if (seenRegions.contains(regions)) {
                throw new BusinessException("运费规则地区重复：" + regions);
            }
            seenRegions.add(regions);
            if (r.getFirstUnit() == null || r.getFirstUnit() <= 0) {
                throw new BusinessException("首件/首重必须大于 0");
            }
            if (r.getFirstPrice() == null || r.getFirstPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("首件/首重价格不能为负");
            }
            if (r.getAdditionalUnit() == null || r.getAdditionalUnit() <= 0) {
                throw new BusinessException("续件/续重单位必须大于 0");
            }
            if (r.getAdditionalPrice() == null || r.getAdditionalPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("续件/续重价格不能为负");
            }
        }
        if (!hasDefault) {
            throw new BusinessException("必须包含一条默认（ALL）运费规则，用于未指定地区");
        }
    }

    private String normalizeRegions(String regionCodes) {
        if (regionCodes == null || regionCodes.isBlank()) {
            return "ALL";
        }
        String normalized = Arrays.stream(regionCodes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toUpperCase)
                .distinct()
                .sorted()
                .collect(Collectors.joining(","));
        return normalized.isEmpty() ? "ALL" : normalized;
    }

    // ------------------------------------------------------------------
    // 运费计算（纯计算，供下单与试算接口复用）
    // ------------------------------------------------------------------

    public BigDecimal calculate(Long templateId, String regionCode, int pieces, int weightGrams, BigDecimal goodsAmount) {
        FreightTemplate t = freightMapper.findTemplateById(templateId);
        if (t == null || !"ACTIVE".equals(t.getStatus())) {
            throw new BusinessException("运费模板不存在或已停用");
        }
        List<FreightRule> rules = freightMapper.findRules(templateId);
        return calculate(t, rules, regionCode, pieces, weightGrams, goodsAmount);
    }

    public BigDecimal calculate(FreightTemplate template, List<FreightRule> rules,
                                String regionCode, int pieces, int weightGrams, BigDecimal goodsAmount) {
        // 1. 满金额包邮
        if (Boolean.TRUE.equals(template.getFreeEnabled()) && template.getFreeAmount() != null
                && goodsAmount != null && goodsAmount.compareTo(template.getFreeAmount()) >= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        // 2. 匹配地区规则：优先精确地区，其次默认 ALL
        FreightRule matched = null;
        FreightRule defaultRule = null;
        String region = regionCode == null ? "" : regionCode.trim().toUpperCase();
        for (FreightRule rule : rules) {
            List<String> codes = Arrays.stream(rule.getRegionCodes().split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList();
            if (codes.contains("ALL")) {
                defaultRule = rule;
            }
            if (!region.isEmpty() && codes.contains(region)) {
                matched = rule;
                break;
            }
        }
        if (matched == null) {
            matched = defaultRule;
        }
        if (matched == null) {
            throw new BusinessException("运费模板缺少默认规则，无法计算运费");
        }
        if (Boolean.TRUE.equals(matched.getFreeEnabled())) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        // 3. 计算计费单位
        long unit = "WEIGHT".equals(template.getChargeType())
                ? Math.max(weightGrams, 1)
                : Math.max(pieces, 1);
        long firstUnit = matched.getFirstUnit();
        BigDecimal fee = matched.getFirstPrice();
        if (unit > firstUnit) {
            long extra = unit - firstUnit;
            long addUnit = matched.getAdditionalUnit();
            long times = (extra + addUnit - 1) / addUnit; // 向上取整
            fee = fee.add(matched.getAdditionalPrice().multiply(BigDecimal.valueOf(times)));
        }
        return fee.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}