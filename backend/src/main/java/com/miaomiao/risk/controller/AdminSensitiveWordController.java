package com.miaomiao.risk.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.risk.service.RiskService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 敏感词后台统一管理。数据库 sensitive_word 是唯一词库，后台增删改后立即刷新短缓存。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/sensitive-words")
@RequirePermission("admin:sensitive-word:manage")
public class AdminSensitiveWordController {

    private final RiskService riskService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(riskService.listSensitiveWords(keyword, category, enabled, page, size));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(riskService.createSensitiveWord(AuthContext.currentUserId(),
                body == null ? null : str(body.get("word")),
                body == null ? null : str(body.get("category"))));
    }

    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        riskService.updateSensitiveWord(AuthContext.currentUserId(), id,
                body == null ? null : str(body.get("word")),
                body == null ? null : str(body.get("category")),
                body == null || body.get("enabled") == null ? null : Boolean.valueOf(String.valueOf(body.get("enabled"))));
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        riskService.deleteSensitiveWord(AuthContext.currentUserId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/import")
    public ApiResponse<Map<String, Object>> importWords(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(riskService.importSensitiveWords(AuthContext.currentUserId(),
                body == null ? null : str(body.get("content")),
                body == null ? null : str(body.get("category"))));
    }

    @PostMapping("/test")
    public ApiResponse<Map<String, Object>> test(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(riskService.testSensitiveWords(body == null ? null : str(body.get("text"))));
    }

    private static String str(Object v) {
        return v == null ? null : v.toString();
    }
}
