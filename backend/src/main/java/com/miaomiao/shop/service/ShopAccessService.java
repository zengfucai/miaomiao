package com.miaomiao.shop.service;

import com.miaomiao.common.BusinessException;
import com.miaomiao.common.ForbiddenException;
import com.miaomiao.merchant.entity.Merchant;
import com.miaomiao.merchant.mapper.MerchantMapper;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.entity.ShopStaff;
import com.miaomiao.shop.mapper.ShopMapper;
import com.miaomiao.shop.mapper.ShopStaffMapper;
import com.miaomiao.user.entity.SysRole;
import com.miaomiao.user.mapper.RoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 店铺数据隔离与权限校验核心：所有店铺维度的操作都必须经过这里。
 * 规则：
 *  - 商家负责人（merchant.user_id == 当前用户）拥有其名下所有店铺的全部权限；
 *  - 店铺员工只能访问被授权（shop_staff.status = ACTIVE）的店铺，且需要对应权限编码；
 *  - 其他任何用户一律拒绝（403）。
 */
@Service
@RequiredArgsConstructor
public class ShopAccessService {

    private final ShopMapper shopMapper;
    private final ShopStaffMapper shopStaffMapper;
    private final MerchantMapper merchantMapper;
    private final RoleMapper roleMapper;

    public Shop requireShop(Long shopId) {
        Shop shop = shopMapper.findById(shopId);
        if (shop == null) {
            throw new BusinessException("店铺不存在");
        }
        return shop;
    }

    public boolean isMerchantOwner(Long userId, Shop shop) {
        if (userId == null || shop == null) {
            return false;
        }
        Merchant merchant = merchantMapper.findById(shop.getMerchantId());
        return merchant != null && userId.equals(merchant.getUserId());
    }

    /** 平台自营店铺没有商家负责人，由拥有 admin:product:manage 的平台人员运营 */
    public boolean isPlatformSelfManager(Shop shop) {
        if (shop == null || !"SELF".equals(shop.getShopType())) {
            return false;
        }
        var user = AuthContext.get();
        return user != null && user.hasPermission("admin:product:manage");
    }

    public void requireShopAccess(Long userId, Long shopId) {
        Shop shop = requireShop(shopId);
        if (isMerchantOwner(userId, shop) || isPlatformSelfManager(shop)) {
            return;
        }
        ShopStaff staff = shopStaffMapper.findByShopAndUser(shopId, userId);
        if (staff == null || !"ACTIVE".equals(staff.getStatus())) {
            throw new ForbiddenException("无权访问该店铺");
        }
    }

    public void requireShopPermission(Long userId, Long shopId, String permission) {
        Shop shop = requireShop(shopId);
        if (isMerchantOwner(userId, shop) || isPlatformSelfManager(shop)) {
            return;
        }
        if (shopStaffMapper.countShopPermission(shopId, userId, permission) == 0) {
            throw new ForbiddenException("您在该店铺没有此操作权限");
        }
    }

    public SysRole requireShopRole(String roleCode) {
        SysRole role = roleMapper.findByCode(roleCode);
        if (role == null || !"SHOP".equals(role.getScope())) {
            throw new BusinessException("店铺角色不存在: " + roleCode);
        }
        return role;
    }
}