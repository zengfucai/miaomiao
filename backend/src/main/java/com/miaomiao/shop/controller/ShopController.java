package com.miaomiao.shop.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import com.miaomiao.shop.dto.CreateShopRequest;
import com.miaomiao.shop.dto.InviteStaffRequest;
import com.miaomiao.shop.dto.UpdateShopRequest;
import com.miaomiao.shop.dto.UpdateStaffRequest;
import com.miaomiao.shop.entity.Shop;
import com.miaomiao.shop.entity.ShopStaff;
import com.miaomiao.shop.service.ShopService;
import com.miaomiao.user.mapper.RoleMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ShopController {

    private final ShopService shopService;
    private final RoleMapper roleMapper;

    // ---------------- 商家：店铺管理 ----------------

    @PostMapping("/merchant/shops")
    public ApiResponse<Shop> createShop(@Valid @RequestBody CreateShopRequest req) {
        return ApiResponse.ok(shopService.createShop(AuthContext.currentUserId(), req));
    }

    @GetMapping("/merchant/shops")
    public ApiResponse<List<Map<String, Object>>> myShops() {
        return ApiResponse.ok(shopService.listMyShops(AuthContext.currentUserId()));
    }

    // ---------------- 店铺维度：每个接口都在服务层做店铺隔离校验 ----------------

    @GetMapping("/shops/{shopId}")
    public ApiResponse<Map<String, Object>> shopDetail(@PathVariable Long shopId) {
        return ApiResponse.ok(shopService.getShopDetail(AuthContext.currentUserId(), shopId));
    }

    @PutMapping("/shops/{shopId}")
    public ApiResponse<Shop> updateShop(@PathVariable Long shopId,
                                        @Valid @RequestBody UpdateShopRequest req) {
        return ApiResponse.ok(shopService.updateShop(AuthContext.currentUserId(), shopId, req));
    }

    @GetMapping("/shops/{shopId}/roles")
    public ApiResponse<List<Map<String, Object>>> shopRoles(@PathVariable Long shopId) {
        // 店铺内成员才可读取可选角色列表
        shopService.getShopDetail(AuthContext.currentUserId(), shopId);
        return ApiResponse.ok(roleMapper.findByScope("SHOP").stream()
                .map(r -> Map.<String, Object>of("code", r.getCode(), "name", r.getName()))
                .toList());
    }

    @GetMapping("/shops/{shopId}/staff")
    public ApiResponse<List<Map<String, Object>>> listStaff(@PathVariable Long shopId) {
        return ApiResponse.ok(shopService.listStaff(AuthContext.currentUserId(), shopId));
    }

    @PostMapping("/shops/{shopId}/staff")
    public ApiResponse<ShopStaff> inviteStaff(@PathVariable Long shopId,
                                              @Valid @RequestBody InviteStaffRequest req) {
        return ApiResponse.ok(shopService.inviteStaff(AuthContext.currentUserId(), shopId, req));
    }

    @PutMapping("/shops/{shopId}/staff/{staffId}")
    public ApiResponse<Void> updateStaff(@PathVariable Long shopId,
                                         @PathVariable Long staffId,
                                         @Valid @RequestBody UpdateStaffRequest req) {
        shopService.updateStaff(AuthContext.currentUserId(), shopId, staffId, req);
        return ApiResponse.ok();
    }

    @DeleteMapping("/shops/{shopId}/staff/{staffId}")
    public ApiResponse<Void> removeStaff(@PathVariable Long shopId, @PathVariable Long staffId) {
        shopService.removeStaff(AuthContext.currentUserId(), shopId, staffId);
        return ApiResponse.ok();
    }
    // ---------------- 当前用户：店铺邀请确认 ----------------

    @GetMapping("/me/shop-invitations")
    public ApiResponse<List<Map<String, Object>>> myInvitations() {
        return ApiResponse.ok(shopService.myInvitations(AuthContext.currentUserId()));
    }

    @PostMapping("/me/shop-invitations/{staffId}/accept")
    public ApiResponse<Void> acceptInvitation(@PathVariable Long staffId) {
        shopService.respondInvitation(AuthContext.currentUserId(), staffId, true);
        return ApiResponse.ok();
    }

    @PostMapping("/me/shop-invitations/{staffId}/reject")
    public ApiResponse<Void> rejectInvitation(@PathVariable Long staffId) {
        shopService.respondInvitation(AuthContext.currentUserId(), staffId, false);
        return ApiResponse.ok();
    }
}
