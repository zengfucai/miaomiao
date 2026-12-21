package com.miaomiao.address.controller;

import com.miaomiao.address.entity.UserAddress;
import com.miaomiao.address.service.AddressService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/addresses")
public class AddressController {

    private final AddressService addressService;

    @GetMapping
    public ApiResponse<List<UserAddress>> list() {
        return ApiResponse.ok(addressService.list(AuthContext.currentUserId()));
    }

    @PostMapping
    public ApiResponse<UserAddress> create(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(addressService.create(AuthContext.currentUserId(), body));
    }

    @PutMapping("/{id}")
    public ApiResponse<UserAddress> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return ApiResponse.ok(addressService.update(AuthContext.currentUserId(), id, body));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        addressService.delete(AuthContext.currentUserId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/default")
    public ApiResponse<UserAddress> setDefault(@PathVariable Long id) {
        return ApiResponse.ok(addressService.setDefault(AuthContext.currentUserId(), id));
    }
}