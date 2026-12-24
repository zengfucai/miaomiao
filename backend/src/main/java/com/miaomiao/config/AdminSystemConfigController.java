package com.miaomiao.config;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.WebUtils;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 后台运营阈值配置。仅系统管理权限可读写，白名单由 PlatformConfigService 控制。
 */
@RestController
@RequestMapping("/api/admin/system-config")
@RequiredArgsConstructor
@RequirePermission("admin:system:manage")
public class AdminSystemConfigController {

    private final PlatformConfigService platformConfigService;
    private final AuditService auditService;

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list() {
        return ApiResponse.ok(platformConfigService.editableThresholds());
    }

    @PutMapping
    public ApiResponse<List<Map<String, Object>>> update(@RequestBody Map<String, Object> body) {
        List<Map<String, Object>> result = platformConfigService.updateThresholds(body);
        auditService.record("SYSTEM_CONFIG_UPDATE", "SYSTEM", null,
                "更新运营阈值：" + body, WebUtils.currentIp());
        return ApiResponse.ok(result);
    }
}
