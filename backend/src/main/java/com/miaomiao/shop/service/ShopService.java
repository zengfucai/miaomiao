package com.miaomiao.shop.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.PageResult;
import com.miaomiao.common.WebUtils;
import com.miaomiao.merchant.entity.Merchant;
import com.miaomiao.merchant.mapper.MerchantMapper;
import com.miaomiao.merchant.service.MerchantService;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.shop.dto.CreateShopRequest;
import com.miaomiao.shop.dto.InviteStaffRequest;
import com.miaomiao.shop.dto.UpdateShopRequest;
import com.miaomiao.shop.dto.UpdateStaffRequest;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.entity.ShopStaff;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.mapper.ShopStaffMapper;
import com.miaomiao.shipping.entity.FreightRule;
import com.miaomiao.shipping.entity.FreightTemplate;
import com.miaomiao.shipping.mapper.FreightMapper;
import com.miaomiao.user.entity.SysRole;
import com.miaomiao.user.entity.SysUser;
import com.miaomiao.user.mapper.RoleMapper;
import com.miaomiao.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ShopService {

    private static final String ROLE_SHOP_OWNER = "SHOP_OWNER";
    private static final int INVITATION_VALID_DAYS = 7;
    private static final List<String> ALLOWED_SHOP_STATUSES = List.of("OPEN", "SUSPENDED", "CLOSED");

    private final ShopMapper shopMapper;
    private final ShopStaffMapper shopStaffMapper;
    private final MerchantMapper merchantMapper;
    private final MerchantService merchantService;
    private final ShopAccessService shopAccess;
    private final RoleMapper roleMapper;
    private final UserMapper userMapper;
    private final FreightMapper freightMapper;
    private final AuditService auditService;
    private final RiskService riskService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    // ------------------------------------------------------------------
    // 商家：创建 / 查看店铺
    // ------------------------------------------------------------------

    @Transactional
    public Shop createShop(Long userId, CreateShopRequest req) {
        Merchant merchant = merchantService.requireMerchant(userId);
        String shopName = req.getShopName() == null ? "" : req.getShopName().trim();
        if (shopName.length() < 2) {
            throw new BusinessException("请填写至少 2 个字符的店铺名称");
        }
        Shop existing = shopMapper.findByMerchantAndName(merchant.getId(), shopName);
        // 幂等防重：已开通/被平台暂停或关闭的同名店铺直接返回，不重复插入
        if (existing != null && !"REJECTED".equals(existing.getStatus())) {
            existing.setReused(true);
            return existing;
        }
        validateImageUrl("店铺 Logo", req.getLogoUrl());
        validateImageUrl("店铺横幅", req.getBannerUrl());
        String hit = riskService.sensitiveHit(shopName, req.getAnnouncement(), req.getDescription());
        if (hit != null) {
            riskService.recordException("SHOP_NAME_SENSITIVE", "HIGH", "新建店铺名称触发敏感词",
                    "商家 " + merchant.getId() + " 申请新建店铺「" + shopName + "」命中敏感词「" + hit + "」，已拦截未建店。",
                    "MERCHANT", merchant.getId(), null);
            throw new BusinessException("店铺名称/公告/简介包含敏感词「" + hit + "」，请修改后再建店");
        }
        Shop sameName = shopMapper.findByShopName(shopName);
        if (sameName != null && (existing == null || !sameName.getId().equals(existing.getId()))) {
            throw new BusinessException(409, "店铺名称「" + shopName + "」已被使用，请更换店名");
        }
        // 被驳回的同名店铺允许商家修改资料后重新开通，不另建重复店铺
        if (existing != null) {
            existing.setShopName(shopName);
            existing.setLogoUrl(blankToNull(req.getLogoUrl()));
            existing.setBannerUrl(blankToNull(req.getBannerUrl()));
            existing.setAnnouncement(blankToNull(req.getAnnouncement()));
            existing.setDescription(blankToNull(req.getDescription()));
            shopMapper.updateInfo(existing);
            jdbcTemplate.update("""
                    UPDATE shop SET status = 'OPEN', reject_reason = NULL, reviewed_by = 0, reviewed_at = NOW(),
                        auto_review_enabled = 0, observation_started_at = NOW(), violation_count = 0
                    WHERE id = ?
                    """, existing.getId());
            ensureOwner(existing.getId(), userId, merchant.getId());
            ensureDefaultFreightTemplate(existing.getId());
            riskService.notifyUser(userId, "店铺已重新开通",
                    "「" + shopName + "」资料已更新并重新开通，可直接发布商品上架销售。", "SHOP", existing.getId());
            auditService.record("SHOP_REOPEN", "SHOP", existing.getId(),
                    "merchantId=" + merchant.getId() + ", shopName=" + shopName + ", from=REJECTED", WebUtils.currentIp());
            Shop reopened = shopMapper.findById(existing.getId());
            reopened.setReused(false);
            return reopened;
        }

        Shop shop = new Shop();
        shop.setMerchantId(merchant.getId());
        shop.setShopName(shopName);
        shop.setLogoUrl(blankToNull(req.getLogoUrl()));
        shop.setBannerUrl(blankToNull(req.getBannerUrl()));
        shop.setAnnouncement(blankToNull(req.getAnnouncement()));
        shop.setDescription(blankToNull(req.getDescription()));
        shop.setShopType("THIRD_PARTY");
        // 平台采用自动审核 + 后台监管：新建店铺直接 OPEN，不再进入人工待审核
        shop.setStatus("OPEN");
        shop.setAutoReviewEnabled(false);
        shop.setObservationStartedAt(LocalDateTime.now());
        shop.setViolationCount(0);
        shopMapper.insert(shop);

        // 商家负责人自动成为该店铺的 SHOP_OWNER，纳入统一的店铺员工/权限模型
        SysRole ownerRole = shopAccess.requireShopRole(ROLE_SHOP_OWNER);
        ShopStaff owner = new ShopStaff();
        owner.setShopId(shop.getId());
        owner.setUserId(userId);
        owner.setRoleId(ownerRole.getId());
        owner.setTitle("店铺负责人");
        owner.setStatus("ACTIVE");
        owner.setInvitedBy(userId);
        shopStaffMapper.insert(owner);

        ensureDefaultFreightTemplate(shop.getId());
        riskService.recordException("SHOP_QUALIFICATION_SPOT_CHECK", "LOW", "新店资质抽查",
                "店铺「" + shopName + "」已自动开通，进入观察期；请抽查营业执照/资质，异常时可暂停或关闭。",
                "SHOP", shop.getId(), shop.getId());
        riskService.notifyUser(userId, "店铺已开通",
                "「" + shopName + "」已自动开店，可直接发布商品上架销售。", "SHOP", shop.getId());
        auditService.record("SHOP_AUTO_OPEN", "SHOP", shop.getId(),
                "merchantId=" + merchant.getId() + ", shopName=" + shopName, WebUtils.currentIp());

        return shopMapper.findById(shop.getId());
    }

    private void ensureOwner(Long shopId, Long userId, Long merchantId) {
        if (shopStaffMapper.findByShopAndUser(shopId, userId) != null) return;
        SysRole ownerRole = shopAccess.requireShopRole(ROLE_SHOP_OWNER);
        ShopStaff owner = new ShopStaff();
        owner.setShopId(shopId);
        owner.setUserId(userId);
        owner.setRoleId(ownerRole.getId());
        owner.setTitle("店铺负责人");
        owner.setStatus("ACTIVE");
        owner.setInvitedBy(userId);
        shopStaffMapper.insert(owner);
    }

    private void validateImageUrl(String label, String url) {
        if (url == null || url.isBlank()) return;
        String v = url.trim();
        if (v.contains("[object") || v.length() > 500) throw new BusinessException(label + "地址格式不正确，请重新上传");
        if (!(v.startsWith("http://") || v.startsWith("https://") || v.startsWith("/api/files/"))) {
            throw new BusinessException(label + "地址格式不正确，请重新上传");
        }
    }

    private void ensureDefaultFreightTemplate(Long shopId) {
        if (!freightMapper.findTemplatesByShop(shopId).isEmpty()) return;
        FreightTemplate t = new FreightTemplate();
        t.setShopId(shopId);
        t.setName("默认包邮模板");
        t.setChargeType("PIECE");
        t.setFreeEnabled(true);
        t.setFreeAmount(java.math.BigDecimal.ZERO);
        t.setStatus("ACTIVE");
        freightMapper.insertTemplate(t);
        FreightRule rule = new FreightRule();
        rule.setTemplateId(t.getId());
        rule.setRegionCodes("ALL");
        rule.setFirstUnit(1);
        rule.setFirstPrice(java.math.BigDecimal.ZERO);
        rule.setAdditionalUnit(1);
        rule.setAdditionalPrice(java.math.BigDecimal.ZERO);
        rule.setFreeEnabled(true);
        rule.setSort(0);
        freightMapper.insertRule(rule);
    }

    /** 我名下（自有或作为员工被授权）的所有店铺，附带我的身份和岗位 */
    public List<Map<String, Object>> listMyShops(Long userId) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();

        Merchant merchant = merchantMapper.findByUserId(userId);
        if (merchant != null) {
            for (Shop shop : shopMapper.findByMerchantId(merchant.getId())) {
                Map<String, Object> item = toShopItem(shop);
                item.put("identity", "OWNER");
                item.put("identityName", "商家负责人");
                item.put("shopsPermissionAll", true);
                result.put(shop.getId(), item);
            }
        }
        for (Shop shop : shopMapper.findByStaffUserId(userId)) {
            if (result.containsKey(shop.getId())) {
                continue;
            }
            ShopStaff staff = shopStaffMapper.findByShopAndUser(shop.getId(), userId);
            Map<String, Object> item = toShopItem(shop);
            item.put("identity", "STAFF");
            item.put("identityName", staff == null ? "员工" : staff.getTitle() == null ? "员工" : staff.getTitle());
            item.put("roleCode", staff == null ? null : staff.getRoleId());
            item.put("shopsPermissionAll", false);
            item.put("permissions", shopStaffMapper.listPermissionCodesByUser(userId).stream()
                    .filter(m -> String.valueOf(shop.getId()).equals(String.valueOf(m.get("shopId"))))
                    .map(m -> String.valueOf(m.get("code")))
                    .distinct().toList());
            result.put(shop.getId(), item);
        }
        // 平台自营店铺：拥有自营商品管理权限的平台人员可见
        var current = com.miaomiao.security.AuthContext.get();
        if (current != null && current.hasPermission("admin:product:manage")) {
            for (Shop shop : shopMapper.search("OPEN", null, 0, 100)) {
                if ("SELF".equals(shop.getShopType()) && !result.containsKey(shop.getId())) {
                    Map<String, Object> item = toShopItem(shop);
                    item.put("identity", "PLATFORM_SELF");
                    item.put("identityName", "平台自营运营");
                    item.put("shopsPermissionAll", true);
                    result.put(shop.getId(), item);
                }
            }
        }
        return new ArrayList<>(result.values());
    }

    public Map<String, Object> getShopDetail(Long userId, Long shopId) {
        shopAccess.requireShopAccess(userId, shopId);
        Shop shop = shopMapper.findById(shopId);

        Map<String, Object> data = toShopItem(shop);
        boolean owner = shopAccess.isMerchantOwner(userId, shop);
        data.put("identity", owner ? "OWNER" : "STAFF");
        ShopStaff staff = shopStaffMapper.findByShopAndUser(shopId, userId);
        data.put("myRoleCode", staff == null ? null : roleIdToCode(staff.getRoleId()));
        data.put("myRoleName", staff == null ? null : roleIdToName(staff.getRoleId()));
        return data;
    }

    // ------------------------------------------------------------------
    // 店铺资料
    // ------------------------------------------------------------------

    public Shop updateShop(Long userId, Long shopId, UpdateShopRequest req) {
        shopAccess.requireShopPermission(userId, shopId, "shop:setting:manage");
        Shop shop = shopMapper.findById(shopId);
        if ("CLOSED".equals(shop.getStatus())) {
            throw new BusinessException("店铺已关闭，无法修改资料");
        }
        String newName = req.getShopName().trim();
        validateImageUrl("店铺 Logo", req.getLogoUrl());
        validateImageUrl("店铺横幅", req.getBannerUrl());
        String hit = riskService.sensitiveHit(newName, req.getAnnouncement(), req.getDescription());
        if (hit != null) {
            throw new BusinessException("店铺名称/公告/简介包含敏感词「" + hit + "」，请修改后再保存");
        }
        Shop sameName = shopMapper.findByShopName(newName);
        if (sameName != null && !sameName.getId().equals(shopId)) {
            throw new BusinessException(409, "店铺名称「" + newName + "」已被使用");
        }
        shop.setShopName(newName);
        shop.setLogoUrl(blankToNull(req.getLogoUrl()));
        shop.setBannerUrl(blankToNull(req.getBannerUrl()));
        shop.setAnnouncement(blankToNull(req.getAnnouncement()));
        shop.setDescription(blankToNull(req.getDescription()));
        shopMapper.updateInfo(shop);
        return shopMapper.findById(shopId);
    }

    // ------------------------------------------------------------------
    // 店铺员工管理
    // ------------------------------------------------------------------

    @Transactional
    public ShopStaff inviteStaff(Long operatorId, Long shopId, InviteStaffRequest req) {
        shopAccess.requireShopPermission(operatorId, shopId, "shop:staff:manage");
        Shop shop = shopAccess.requireShop(shopId);
        if (!"OPEN".equals(shop.getStatus()) && !"PENDING".equals(shop.getStatus())) {
            throw new BusinessException("当前店铺状态不允许邀请员工");
        }
        List<String> codes = new ArrayList<>();
        if (req.getRoleCodes() != null && !req.getRoleCodes().isEmpty()) {
            codes.addAll(req.getRoleCodes());
        } else if (req.getRoleCode() != null && !req.getRoleCode().isBlank()) {
            codes.add(req.getRoleCode());
        }
        List<String> distinctCodes = codes.stream().filter(c -> c != null && !c.isBlank())
                .map(String::trim).distinct().toList();
        if (distinctCodes.isEmpty()) {
            throw new BusinessException("请至少选择一个店铺角色");
        }
        List<SysRole> roles = new ArrayList<>();
        for (String code : distinctCodes) {
            SysRole r = shopAccess.requireShopRole(code);
            if (ROLE_SHOP_OWNER.equals(r.getCode())) {
                throw new BusinessException("店铺负责人角色不可通过邀请分配");
            }
            roles.add(r);
        }
        SysRole primary = roles.get(0);
        String extraIds = roles.size() > 1 ? roles.subList(1, roles.size()).stream()
                .map(r -> String.valueOf(r.getId())).reduce((a, b) -> a + "," + b).orElse(null) : null;

        SysUser target = userMapper.findByUsername(req.getUsername().trim());
        if (target == null) {
            throw new BusinessException("被邀请的用户不存在");
        }
        if (!"NORMAL".equals(target.getStatus())) {
            throw new BusinessException("被邀请的账号已被禁用");
        }
        if (target.getId().equals(operatorId)) {
            throw new BusinessException("不能邀请自己");
        }
        if (shopAccess.isMerchantOwner(target.getId(), shop)) {
            throw new BusinessException("该用户已是店铺负责人");
        }
        ShopStaff existing = shopStaffMapper.findByShopAndUser(shopId, target.getId());
        if (existing != null && "ACTIVE".equals(existing.getStatus())) {
            throw new BusinessException("该用户已是本店员工");
        }
        LocalDateTime invitedAt = LocalDateTime.now();
        if (existing != null) {
            existing.setRoleId(primary.getId());
            existing.setExtraRoleIds(extraIds);
            existing.setTitle(blankToNull(req.getTitle()));
            existing.setStatus("INVITED");
            existing.setInvitedBy(operatorId);
            existing.setInvitedAt(invitedAt);
            shopStaffMapper.update(existing);
        } else {
            existing = new ShopStaff();
            existing.setShopId(shopId);
            existing.setUserId(target.getId());
            existing.setRoleId(primary.getId());
            existing.setExtraRoleIds(extraIds);
            existing.setTitle(blankToNull(req.getTitle()));
            existing.setStatus("INVITED");
            existing.setInvitedBy(operatorId);
            existing.setInvitedAt(invitedAt);
            shopStaffMapper.insert(existing);
        }
        // 通知被邀请人前往「个人中心 - 店铺邀请」确认
        jdbcTemplate.update("""
                INSERT INTO notification(user_id, type, title, content, biz_type, biz_id)
                VALUES(?, 'SYSTEM', '收到店铺员工邀请', ?, 'SHOP_INVITE', ?)
                """, target.getId(), "店铺「" + shop.getShopName() + "」邀请您加入，请前往个人中心确认。", existing.getId());
        auditService.record("SHOP_STAFF_INVITE", "SHOP", shopId,
                "userId=" + target.getId() + ", roles=" + distinctCodes + ", status=INVITED", WebUtils.currentIp());
        return shopStaffMapper.findByShopAndUser(shopId, target.getId());
    }

    /** 当前用户的店铺邀请：待确认 / 已过期 / 已拒绝 */
    public List<Map<String, Object>> myInvitations(Long userId) {
        shopStaffMapper.expireInvitations(userId);
        return shopStaffMapper.listInvitationsByUser(userId).stream().map(staff -> {
            Map<String, Object> item = toStaffItem(staff);
            item.put("shopId", staff.getShopId());
            item.put("shopName", staff.getShopName());
            return item;
        }).toList();
    }

    /**
     * 被邀请人确认邀请。只有 INVITED 状态可以接受或拒绝；
     * 过期邀请会落为 EXPIRED，商家不能越过确认直接把邀请改成 ACTIVE。
     */
    public void respondInvitation(Long userId, Long staffId, boolean accept) {
        ShopStaff staff = shopStaffMapper.findById(staffId);
        if (staff == null || !userId.equals(staff.getUserId())) {
            throw new BusinessException("邀请不存在或无权处理");
        }
        // 重复点击/网络重试：已接受或已拒绝时按幂等成功处理
        if (accept && "ACTIVE".equals(staff.getStatus())) return;
        if (!accept && "REJECTED".equals(staff.getStatus())) return;
        if (!"INVITED".equals(staff.getStatus())) {
            throw new BusinessException("邀请不存在或已处理");
        }
        LocalDateTime invitedAt = staff.getInvitedAt() != null ? staff.getInvitedAt() : staff.getCreatedAt();
        if (invitedAt == null || invitedAt.plusDays(INVITATION_VALID_DAYS).isBefore(LocalDateTime.now())) {
            staff.setStatus("EXPIRED");
            shopStaffMapper.update(staff);
            throw new BusinessException("邀请已过期，请让商家重新邀请");
        }
        Shop shop = shopAccess.requireShop(staff.getShopId());
        if (!"OPEN".equals(shop.getStatus()) && !"PENDING".equals(shop.getStatus())) {
            throw new BusinessException("店铺当前状态不可加入，请联系商家");
        }
        String beforeStatus = staff.getStatus();
        staff.setStatus(accept ? "ACTIVE" : "REJECTED");
        shopStaffMapper.update(staff);
        auditService.record(accept ? "SHOP_STAFF_ACCEPT" : "SHOP_STAFF_REJECT", "SHOP", staff.getShopId(),
                "staffId=" + staffId + ", userId=" + userId, WebUtils.currentIp(),
                "status=" + beforeStatus, "status=" + staff.getStatus());
    }

    public List<Map<String, Object>> listStaff(Long userId, Long shopId) {
        shopAccess.requireShopPermission(userId, shopId, "shop:staff:manage");
        shopStaffMapper.expireInvitationsByShop(shopId);
        return shopStaffMapper.listByShop(shopId).stream().map(this::toStaffItem).toList();
    }

    @Transactional
    public void updateStaff(Long operatorId, Long shopId, Long staffId, UpdateStaffRequest req) {
        shopAccess.requireShopPermission(operatorId, shopId, "shop:staff:manage");
        ShopStaff staff = shopStaffMapper.findById(staffId);
        if (staff == null || !staff.getShopId().equals(shopId)) {
            throw new BusinessException("员工记录不存在");
        }
        if (staff.getUserId().equals(operatorId)) {
            throw new BusinessException("不能修改自己的员工权限");
        }
        SysRole currentRole = roleMapper.findById(staff.getRoleId());
        if (currentRole != null && ROLE_SHOP_OWNER.equals(currentRole.getCode())) {
            throw new BusinessException("不能修改店铺负责人的权限");
        }
        if (req.getRoleCode() != null && !req.getRoleCode().isBlank()) {
            SysRole role = shopAccess.requireShopRole(req.getRoleCode());
            if (ROLE_SHOP_OWNER.equals(role.getCode())) {
                throw new BusinessException("不能将员工设置为店铺负责人");
            }
            staff.setRoleId(role.getId());
        }
        if (req.getTitle() != null) {
            staff.setTitle(blankToNull(req.getTitle()));
        }
        if (req.getStatus() != null && !req.getStatus().isBlank()) {
            if ("ACTIVE".equals(req.getStatus())) {
                if (!"ACTIVE".equals(staff.getStatus())) {
                    throw new BusinessException("员工邀请需由被邀请人确认后生效；已过期或被拒绝的请重新邀请");
                }
            } else if ("REMOVED".equals(req.getStatus())) {
                if (!"ACTIVE".equals(staff.getStatus())) {
                    throw new BusinessException("只有在职员工可以移除");
                }
            }
            staff.setStatus(req.getStatus());
        }
        shopStaffMapper.update(staff);
        auditService.record("SHOP_STAFF_UPDATE", "SHOP", shopId,
                "staffId=" + staffId + ", roleId=" + staff.getRoleId() + ", status=" + staff.getStatus(),
                WebUtils.currentIp());
    }

    public void removeStaff(Long operatorId, Long shopId, Long staffId) {
        UpdateStaffRequest req = new UpdateStaffRequest();
        req.setStatus("REMOVED");
        updateStaff(operatorId, shopId, staffId, req);
    }

    // ------------------------------------------------------------------
    // 平台端：店铺管理 / 审核
    // ------------------------------------------------------------------

    /** 管理员代建/绑定店铺：选择已通过入驻的商家并创建待审核店铺，管理员可直接审核 */
    @Transactional
    public Shop adminCreateShop(Long adminId, Long merchantId, String shopName, String logoUrl) {
        if (merchantId == null) throw new BusinessException("请选择商家");
        String name = shopName == null ? "" : shopName.trim();
        if (name.length() < 2 || name.length() > 100) throw new BusinessException("请填写 2~100 个字符的店铺名称");
        Merchant merchant = merchantMapper.findById(merchantId);
        if (merchant == null) throw new BusinessException(404, "商家不存在");
        CreateShopRequest req = new CreateShopRequest();
        req.setShopName(name);
        req.setLogoUrl(logoUrl);
        Shop created = createShop(merchant.getUserId(), req);
        auditService.record("ADMIN_SHOP_CREATE", "SHOP", created.getId(),
                "merchantId=" + merchantId + ", shopName=" + name + ", adminId=" + adminId, WebUtils.currentIp());
        return created;
    }

    public PageResult<Shop> adminSearchShops(String status, String keyword, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        List<Shop> list = shopMapper.search(status, keyword, (safePage - 1) * safeSize, safeSize);
        long total = shopMapper.countSearch(status, keyword);
        return new PageResult<>(list, total, safePage, safeSize);
    }

    public void approveShop(Long operatorId, Long shopId) {
        Shop shop = shopAccess.requireShop(shopId);
        if (!"PENDING".equals(shop.getStatus())) {
            throw new BusinessException("当前店铺不是待审核状态");
        }
        shopMapper.review(shopId, "OPEN", null, operatorId);
        // 新店审核通过时自动生成一份默认包邮运费模板，避免上架实体商品时卡在“必须选择运费模板”
        if (freightMapper.findTemplatesByShop(shopId).isEmpty()) {
            FreightTemplate t = new FreightTemplate();
            t.setShopId(shopId);
            t.setName("默认包邮模板");
            t.setChargeType("PIECE");
            t.setFreeEnabled(true);
            t.setFreeAmount(java.math.BigDecimal.ZERO);
            t.setStatus("ACTIVE");
            freightMapper.insertTemplate(t);
            FreightRule rule = new FreightRule();
            rule.setTemplateId(t.getId());
            rule.setRegionCodes("ALL");
            rule.setFirstUnit(1);
            rule.setFirstPrice(java.math.BigDecimal.ZERO);
            rule.setAdditionalUnit(1);
            rule.setAdditionalPrice(java.math.BigDecimal.ZERO);
            rule.setFreeEnabled(true);
            rule.setSort(0);
            freightMapper.insertRule(rule);
        }
        auditService.record("SHOP_APPROVE", "SHOP", shopId, "shopName=" + shop.getShopName(), WebUtils.currentIp());
    }

    public void rejectShop(Long operatorId, Long shopId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("请填写驳回原因");
        }
        Shop shop = shopAccess.requireShop(shopId);
        if (!"PENDING".equals(shop.getStatus())) {
            throw new BusinessException("当前店铺不是待审核状态");
        }
        shopMapper.review(shopId, "REJECTED", reason.trim(), operatorId);
        auditService.record("SHOP_REJECT", "SHOP", shopId, "reason=" + reason, WebUtils.currentIp());
    }

    public void adminUpdateShopStatus(Long operatorId, Long shopId, String status, String reason) {
        if (!ALLOWED_SHOP_STATUSES.contains(status)) {
            throw new BusinessException("店铺状态只能为 OPEN / SUSPENDED / CLOSED");
        }
        Shop shop = shopAccess.requireShop(shopId);
        if ("SELF".equals(shop.getShopType()) && !"OPEN".equals(status)) {
            throw new BusinessException("平台自营店铺不可停用或关闭");
        }
        if (!"OPEN".equals(status) && (reason == null || reason.isBlank())) {
            throw new BusinessException("暂停或关闭店铺必须填写原因，商家会收到通知并可申诉");
        }
        String oldStatus = shop.getStatus();
        shopMapper.updateStatus(shopId, status);
        String finalReason = reason == null || reason.isBlank() ? "平台恢复营业" : reason.trim();
        riskService.logShopStatus(shopId, oldStatus, status, finalReason, operatorId);
        riskService.notifyShop(shopId,
                "OPEN".equals(status) ? "店铺已恢复营业" : "店铺已被平台" + ("CLOSED".equals(status) ? "关闭" : "暂停"),
                "OPEN".equals(status) ? "店铺已恢复正常营业，商品重新对买家可见。"
                        : "原因：" + finalReason + "。如有异议，可在商家端提交申诉，管理员复核后可恢复。",
                "SHOP", shopId);
        if (!"OPEN".equals(status)) {
            riskService.recordException("SHOP_STATUS", "HIGH",
                    "平台" + ("CLOSED".equals(status) ? "关闭" : "暂停") + "店铺：" + shop.getShopName(),
                    finalReason, "SHOP", shopId, shopId);
        }
        auditService.record("SHOP_STATUS_UPDATE", "SHOP", shopId,
                "status=" + status + ", reason=" + finalReason, WebUtils.currentIp());
    }

    // ------------------------------------------------------------------
    // 辅助
    // ------------------------------------------------------------------

    private Map<String, Object> toShopItem(Shop shop) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", shop.getId());
        item.put("merchantId", shop.getMerchantId());
        item.put("merchantName", shop.getMerchantName());
        item.put("shopName", shop.getShopName());
        item.put("logoUrl", shop.getLogoUrl());
        item.put("bannerUrl", shop.getBannerUrl());
        item.put("announcement", shop.getAnnouncement());
        item.put("description", shop.getDescription());
        item.put("shopType", shop.getShopType());
        item.put("status", shop.getStatus());
        item.put("rejectReason", shop.getRejectReason());
        item.put("createdAt", shop.getCreatedAt());
        item.put("autoReviewEnabled", shop.getAutoReviewEnabled());
        item.put("violationCount", shop.getViolationCount());
        item.put("listingLimit", shop.getListingLimit());
        if (shop.getListingLimit() != null) {
            Map<String, Object> limit = jdbcTemplate.query("""
                    SELECT detail, created_at AS createdAt FROM risk_exception
                    WHERE shop_id = ? AND type = 'LISTING_LIMIT' AND status = 'OPEN'
                    ORDER BY id DESC LIMIT 1
                    """, rs -> rs.next() ? Map.of(
                    "detail", rs.getString("detail") == null ? "" : rs.getString("detail"),
                    "createdAt", rs.getTimestamp("createdAt") == null ? "" : rs.getTimestamp("createdAt").toLocalDateTime().toString()
            ) : null, shop.getId());
            item.put("listingLimitReason", limit == null ? "店铺违规累计触发在售数量限制" : limit.get("detail"));
            item.put("listingLimitSince", limit == null ? null : limit.get("createdAt"));
            item.put("listingLimitRelease", "无自动到期。提交申诉并经平台复核通过后自动解除，或由平台在商家管理中手动解除。");
        }
        item.put("observationStartedAt", shop.getObservationStartedAt());
        return item;
    }

    private Map<String, Object> toStaffItem(ShopStaff staff) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", staff.getId());
        item.put("userId", staff.getUserId());
        item.put("username", staff.getUsername());
        item.put("nickname", staff.getNickname());
        item.put("roleCode", staff.getRoleCode());
        item.put("roleName", staff.getRoleName());
        item.put("roleNames", staff.getRoleNames() == null || staff.getRoleNames().isBlank() ? staff.getRoleName() : staff.getRoleNames());
        item.put("title", staff.getTitle());
        item.put("status", staff.getStatus());
        LocalDateTime invitedAt = staff.getInvitedAt() != null ? staff.getInvitedAt() : staff.getCreatedAt();
        item.put("invitedAt", invitedAt);
        item.put("expiresAt", invitedAt == null ? null : invitedAt.plusDays(INVITATION_VALID_DAYS));
        long expiresInSeconds = invitedAt == null ? 0L
                : Math.max(0L, java.time.Duration.between(LocalDateTime.now(), invitedAt.plusDays(INVITATION_VALID_DAYS)).getSeconds());
        item.put("expiresInSeconds", expiresInSeconds);
        item.put("expired", "EXPIRED".equals(staff.getStatus())
                || (invitedAt != null && invitedAt.plusDays(INVITATION_VALID_DAYS).isBefore(LocalDateTime.now())));
        item.put("createdAt", staff.getCreatedAt());
        return item;
    }

    private String roleIdToCode(Long roleId) {
        SysRole role = roleMapper.findById(roleId);
        return role == null ? null : role.getCode();
    }

    private String roleIdToName(Long roleId) {
        SysRole role = roleMapper.findById(roleId);
        return role == null ? null : role.getName();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}