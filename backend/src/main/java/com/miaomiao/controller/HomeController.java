package com.miaomiao.controller;

import com.miaomiao.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HomeController {

    @GetMapping("/")
    public ApiResponse<Map<String, Object>> home() {
        return ApiResponse.ok(Map.of(
                "name", "喵喵购物",
                "nameEn", "MiaoMiao Shopping",
                "message", "MiaoMiao Shopping 后端运行正常"
        ));
    }
}