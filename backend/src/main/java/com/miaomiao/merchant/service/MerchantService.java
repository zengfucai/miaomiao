package com.miaomiao.merchant.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.merchant.dto.MerchantApplyRequest;
import com.miaomiao.merchant.entity.Merchant;
import com.miaomiao.merchant.entity.MerchantApplication;
import com.miaomiao.merchant.mapper.MerchantApplicationMapper;
import com.miaomiao.merchant.mapper.MerchantMapper;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.shipping.entity.FreightRule;
import com.miaomiao.shipping.entity.FreightTemplate;
import com.miaomiao.shipping.mapper.FreightMapper;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class MerchantService {

    private final MerchantMapper merchantMapper;
    private final MerchantApplicationMapper applicationMapper;
    private final UserService userService;
    private final AuditService auditService;
    private final JdbcTemplate jdbcTemplate;
    private final ShopMapper shopMapper;
    private final FreightMapper freightMapper;
    private final RiskService riskService;

    @Transactional
    public MerchantApplication apply(Long userId, MerchantApplyRequest req) {
        Merchant existing = merchantMapper.findByUserId(userId);
        if (existing != null && "NORMAL".equals(existing.getStatus())) {
            throw new BusinessException("您已经完成商家入驻，无需重复申请；如需再开一家店，请在商家工作台创建店铺");
        }
        List<MerchantApplication> mine = applicationMapper.findByUserId(userId);
        boolean hasPending = mine.stream().anyMatch(a -> "PENDING".equals(a.getStatus()));
        if (hasPending) {
            throw new BusinessException("您已有一条待审核的入驻申请，请耐心等待");
        }

        String merchantName = req.getMerchantName() == null ? "" : req.getMerchantName().trim();
        String shopName = req.getShopName() == null ? "" : req.getShopName().trim();
        String licenseNo = blankToNull(req.getLicenseNo());
        String licenseImage = blankToNull(req.getLicenseImage());
        String shopLogo = blankToNull(req.getShopLogo());
        if (merchantName.length() < 2) { throw new BusinessException("请填写至少 2 个字的商家名称"); }
        if (licenseNo == null) { throw new BusinessException("请填写营业执照/证件编号"); }
        if (!licenseNo.matches("^[0-9A-Za-z\\-]{6,64}$")) {
            throw new BusinessException("证件编号格式不正确，应为 6~64 位数字、字母或短横线");
        }
        if (licenseImage == null) { throw new BusinessException("请上传营业执照/证件照片"); }
        if (shopName.length() < 2 || shopName.length() > 60) {
            throw new BusinessException("请填写 2~60 个字符的店铺名称");
        }
        if (shopLogo == null) { throw new BusinessException("请上传店铺 Logo"); }
        validateImageUrl("营业执照/证件照片", licenseImage);
        validateImageUrl("店铺 Logo", shopLogo);

        // 系统预审：证件号重复、敏感词、店名占用直接拦截并说明原因，不进入人工队列
        Integer duplicate = jdbcTemplate.queryForObject("""
                SELECT (SELECT COUNT(*) FROM merchant WHERE license_no = ?)
                     + (SELECT COUNT(*) FROM merchant_application
                        WHERE license_no = ? AND status IN ('PENDING','APPROVED') AND user_id <> ?)
                """, Integer.class, licenseNo, licenseNo, userId);
        if (duplicate != null && duplicate > 0) {
            throw new BusinessException(409, "该证件编号已被其他商家使用，不能重复入驻；如有疑问请联系平台客服");
        }
        String hit = riskService.sensitiveHit(merchantName, shopName, req.getDescription());
        if (hit != null) {
            throw new BusinessException("商家名称、店铺名称或简介包含敏感词「" + hit + "」，请修改后再提交");
        }
        if (shopMapper.findByShopName(shopName) != null) {
            throw new BusinessException(409, "店铺名称「" + shopName + "」已被使用，请更换店名");
        }

        MerchantApplication app = new MerchantApplication();
        app.setUserId(userId);
        app.setMerchantName(merchantName);
        app.setMerchantType(req.getMerchantType() == null ? "INDIVIDUAL" : req.getMerchantType());
        app.setContactName(req.getContactName().trim());
        app.setContactPhone(req.getContactPhone().trim());
        app.setLicenseNo(licenseNo);
        app.setLicenseImage(licenseImage);
        app.setDescription(blankToNull(req.getDescription()));
        app.setShopName(shopName);
        app.setShopLogo(shopLogo);
        app.setStatus("APPROVED");
        applicationMapper.insert(app);
        jdbcTemplate.update("UPDATE merchant_application SET reviewed_by = 0, reviewed_at = NOW() WHERE id = ?", app.getId());

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setMerchantName(app.getMerchantName());
        merchant.setMerchantType(app.getMerchantType());
        merchant.setContactName(app.getContactName());
        merchant.setContactPhone(app.getContactPhone());
        merchant.setLicenseNo(app.getLicenseNo());
        merchant.setLicenseImage(app.getLicenseImage());
        merchant.setDescription(app.getDescription());
        merchant.setStatus("NORMAL");
        merchantMapper.insert(merchant);

        userService.grantRole(userId, UserService.ROLE_MERCHANT, "MEMBER");

        Shop shop = autoOpenShop(merchant, userId, shopName, shopLogo);
        riskService.notifyUser(userId, "入驻已自动通过，店铺已开通",
                "系统预审已通过，「" + shopName + "」已自动开店，现在就可以发布商品开始销售。",
                "SHOP", shop.getId());
        auditService.record("MERCHANT_AUTO_APPROVE", "MERCHANT_APPLICATION", app.getId(),
                "merchantId=" + merchant.getId() + ", shopId=" + shop.getId() + ", userId=" + userId,
                WebUtils.currentIp());
        app.setReviewedBy(0L);
        app.setReviewedAt(LocalDateTime.now());
        return app;
    }

    public List<MerchantApplication> myApplications(Long userId) {
        return applicationMapper.findByUserId(userId);
    }

    public Merchant myMerchant(Long userId) {
        return merchantMapper.findByUserId(userId);
    }

    /** 获取当前用户已审核通过且状态正常的商家主体，否则抛出业务异常 */
    public Merchant requireMerchant(Long userId) {
        Merchant merchant = merchantMapper.findByUserId(userId);
        if (merchant == null) {
            throw new BusinessException("您还不是商家，请先提交商家入驻申请");
        }
        if (!"NORMAL".equals(merchant.getStatus())) {
            throw new BusinessException("商家账号当前不可用：" + statusLabel(merchant.getStatus()));
        }
        return merchant;
    }

    public boolean isMerchant(Long userId) {
        Merchant merchant = merchantMapper.findByUserId(userId);
        return merchant != null && "NORMAL".equals(merchant.getStatus());
    }

    public PageResult<MerchantApplication> listApplications(String status, int page, int size) {
        // 历史空白资质申请不再进入待审队列：缺证件号或缺资质图自动驳回并说明原因
        jdbcTemplate.update("""
                UPDATE merchant_application
                SET status = 'REJECTED',
                    reject_reason = '历史申请缺少营业执照编号或资质照片，已自动驳回，请补充资质后重新提交',
                    reviewed_at = NOW()
                WHERE status = 'PENDING'
                  AND (license_no IS NULL OR TRIM(license_no) = '' OR license_image IS NULL OR TRIM(license_image) = '')
                """);
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<MerchantApplication> list = applicationMapper.search(status, (safePage - 1) * safeSize, safeSize);
        long total = applicationMapper.countSearch(status);
        return new PageResult<>(list, total, safePage, safeSize);
    }

    @Transactional
    public Merchant approve(Long operatorId, Long applicationId) {
        MerchantApplication app = applicationMapper.findById(applicationId);
        if (app == null) {
            throw new BusinessException("入驻申请不存在");
        }
        if (!"PENDING".equals(app.getStatus())) {
            throw new BusinessException("该申请已处理，不能重复审核");
        }
        if (app.getLicenseNo() == null || app.getLicenseNo().isBlank()) {
            throw new BusinessException("该申请缺少营业执照/证件编号，不能审核通过；请驳回并让商家补充");
        }
        if (app.getLicenseImage() == null || app.getLicenseImage().isBlank()) {
            throw new BusinessException("该申请缺少资质照片，不能审核通过；请驳回并让商家补充");
        }
        if (merchantMapper.findByUserId(app.getUserId()) != null) {
            throw new BusinessException("该用户已有商家主体，无法重复创建");
        }
        int updated = applicationMapper.review(applicationId, "APPROVED", null, operatorId);
        if (updated == 0) {
            throw new BusinessException("该申请已处理，不能重复审核");
        }

        Merchant merchant = new Merchant();
        merchant.setUserId(app.getUserId());
        merchant.setMerchantName(app.getMerchantName());
        merchant.setMerchantType(app.getMerchantType());
        merchant.setContactName(app.getContactName());
        merchant.setContactPhone(app.getContactPhone());
        merchant.setLicenseNo(app.getLicenseNo());
        merchant.setLicenseImage(app.getLicenseImage());
        merchant.setDescription(app.getDescription());
        merchant.setStatus("NORMAL");
        merchantMapper.insert(merchant);

        userService.grantRole(app.getUserId(), UserService.ROLE_MERCHANT, "MEMBER");
        String approvedShopName = app.getShopName() == null || app.getShopName().isBlank()
                ? app.getMerchantName() + "的店铺" : app.getShopName();
        Shop shop = autoOpenShop(merchant, app.getUserId(), approvedShopName, app.getShopLogo());
        jdbcTemplate.update("""
                INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                VALUES(?, 'SYSTEM', '商家入驻审核已通过，店铺已开通', ?, 'SHOP', ?)
                """, app.getUserId(), "「" + shop.getShopName() + "」已自动开店，可直接发布商品上架销售。", shop.getId());
        auditService.record("MERCHANT_APPROVE", "MERCHANT_APPLICATION", applicationId,
                "merchantId=" + merchant.getId() + ", userId=" + app.getUserId(), WebUtils.currentIp());
        return merchant;
    }

    /** 存量 PENDING 入驻申请按现行自动预审口径一次性处理，与 apply/approve 共用建店全流程 */
    @Transactional
    public int autoApprovePendingApplications() {
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT id FROM merchant_application
                WHERE status = 'PENDING'
                  AND license_no IS NOT NULL AND TRIM(license_no) <> ''
                  AND license_image IS NOT NULL AND TRIM(license_image) <> ''
                  AND license_image NOT LIKE '%[object%'
                ORDER BY id
                """, Long.class);
        int done = 0;
        for (Long id : ids) {
            MerchantApplication app = applicationMapper.findById(id);
            if (app == null || !"PENDING".equals(app.getStatus())) continue;
            if (merchantMapper.findByUserId(app.getUserId()) != null) continue;
            try {
                approve(0L, id);
                done++;
            } catch (Exception e) {
                log.warn("存量入驻申请自动通过失败，保留待人工处理：applicationId={}, {}", id, e.getMessage());
            }
        }
        return done;
    }

    /** 入驻/历史审核共用同一建店流程：机器检查 + 自动 OPEN + 店主 + 默认包邮 + 观察期 + 资质抽查 */
    private Shop autoOpenShop(Merchant merchant, Long userId, String rawName, String logo) {
        String base = rawName == null || rawName.isBlank() ? merchant.getMerchantName() + "的店铺" : rawName.trim();
        String shopName = base;
        int seq = 2;
        while (shopMapper.findByShopName(shopName) != null) {
            shopName = base + "-" + seq++;
            if (seq > 50) throw new BusinessException("店铺名称重复过多，请更换店名");
        }
        String hit = riskService.sensitiveHit(shopName);
        if (hit != null) {
            riskService.recordException("SHOP_NAME_SENSITIVE", "HIGH", "入驻建店名称触发敏感词",
                    "商家 " + merchant.getId() + " 的店铺「" + shopName + "」命中敏感词「" + hit + "」，已拦截建店。",
                    "MERCHANT", merchant.getId(), null);
            throw new BusinessException("店铺名称包含敏感词「" + hit + "」，请修改后再提交");
        }
        Shop shop = new Shop();
        shop.setMerchantId(merchant.getId());
        shop.setShopName(shopName);
        shop.setLogoUrl(logo);
        shop.setShopType("THIRD_PARTY");
        shop.setStatus("OPEN");
        shop.setAutoReviewEnabled(false);
        shop.setObservationStartedAt(LocalDateTime.now());
        shop.setViolationCount(0);
        shopMapper.insert(shop);

        Long ownerRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_role WHERE code = 'SHOP_OWNER' LIMIT 1", Long.class);
        jdbcTemplate.update("""
                INSERT INTO shop_staff(shop_id, user_id, role_id, title, status, invited_by)
                VALUES(?, ?, ?, '店铺负责人', 'ACTIVE', ?)
                """, shop.getId(), userId, ownerRoleId, userId);

        if (freightMapper.findTemplatesByShop(shop.getId()).isEmpty()) {
            FreightTemplate t = new FreightTemplate();
            t.setShopId(shop.getId());
            t.setName("默认包邮模板");
            t.setChargeType("PIECE");
            t.setFreeEnabled(true);
            t.setFreeAmount(BigDecimal.ZERO);
            t.setStatus("ACTIVE");
            freightMapper.insertTemplate(t);
            FreightRule rule = new FreightRule();
            rule.setTemplateId(t.getId());
            rule.setRegionCodes("ALL");
            rule.setFirstUnit(1);
            rule.setFirstPrice(BigDecimal.ZERO);
            rule.setAdditionalUnit(1);
            rule.setAdditionalPrice(BigDecimal.ZERO);
            rule.setFreeEnabled(true);
            rule.setSort(0);
            freightMapper.insertRule(rule);
        }
        riskService.recordException("SHOP_QUALIFICATION_SPOT_CHECK", "LOW", "新店资质抽查",
                "店铺「" + shopName + "」已自动开通，进入观察期；请抽查资质，异常时可暂停或关闭。",
                "SHOP", shop.getId(), shop.getId());
        return shop;
    }

    @Transactional
    public void reject(Long operatorId, Long applicationId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("请填写驳回原因");
        }
        MerchantApplication app = applicationMapper.findById(applicationId);
        if (app == null) {
            throw new BusinessException("入驻申请不存在");
        }
        int updated = applicationMapper.review(applicationId, "REJECTED", reason.trim(), operatorId);
        if (updated == 0) {
            throw new BusinessException("该申请已处理，不能重复审核");
        }
        auditService.record("MERCHANT_REJECT", "MERCHANT_APPLICATION", applicationId,
                "reason=" + reason, WebUtils.currentIp());
    }

    private void validateImageUrl(String label, String url) {
        String v = url == null ? "" : url.trim();
        if (v.isEmpty() || v.length() > 500 || v.contains("[object")) {
            throw new BusinessException(label + "地址格式不正确，请重新上传");
        }
        if (!(v.startsWith("http://") || v.startsWith("https://") || v.startsWith("/api/files/"))) {
            throw new BusinessException(label + "地址格式不正确，请重新上传");
        }
    }

    private String statusLabel(String status) {
        return switch (status) {
            case "DISABLED" -> "已停用";
            case "FROZEN" -> "已冻结";
            default -> status;
        };
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
