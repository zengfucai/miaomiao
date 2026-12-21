package com.miaomiao.admin.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/api/admin/ops")
@RequiredArgsConstructor
public class AdminOpsController {

    private static final String BACKUP_DIR = "/root/miaomiao-backups";
    private static final String BACKUP_SCRIPT = "/root/backup-miaomiao.sh";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final JdbcTemplate jdbc;

    @GetMapping("/status")
    @RequirePermission("admin:system:manage")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> data = new LinkedHashMap<>();

        File root = new File("/");
        long total = root.getTotalSpace();
        long free = root.getUsableSpace();
        long used = Math.max(0, total - free);
        Map<String, Object> disk = new LinkedHashMap<>();
        disk.put("totalGb", round1(total / 1024.0 / 1024.0 / 1024.0));
        disk.put("usedGb", round1(used / 1024.0 / 1024.0 / 1024.0));
        disk.put("freeGb", round1(free / 1024.0 / 1024.0 / 1024.0));
        disk.put("usedPercent", total == 0 ? 0 : Math.round(used * 1000.0 / total) / 10.0);
        disk.put("healthy", total > 0 && used * 100.0 / total < 90);
        data.put("disk", disk);

        Runtime rt = Runtime.getRuntime();
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("heapUsedMb", round1(heap.getUsed() / 1024.0 / 1024.0));
        jvm.put("heapMaxMb", round1(heap.getMax() / 1024.0 / 1024.0));
        jvm.put("heapUsedPercent", heap.getMax() <= 0 ? 0 : Math.round(heap.getUsed() * 1000.0 / heap.getMax()) / 10.0);
        jvm.put("uptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        jvm.put("availableProcessors", rt.availableProcessors());
        data.put("jvm", jvm);

        Object dbSize = null;
        try {
            dbSize = jdbc.queryForObject("SELECT ROUND(SUM(data_length + index_length) / 1024 / 1024, 2) FROM information_schema.tables WHERE table_schema = DATABASE()", Object.class);
        } catch (Exception ignored) {
        }
        data.put("dbSizeMb", dbSize == null ? 0 : dbSize);

        List<Map<String, Object>> backups = new ArrayList<>();
        File dir = new File(BACKUP_DIR);
        File[] files = dir.listFiles((d, name) -> name.endsWith(".sql.gz") || name.endsWith(".sql"));
        if (files != null) {
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            for (int i = 0; i < Math.min(files.length, 10); i++) {
                File f = files[i];
                Map<String, Object> b = new LinkedHashMap<>();
                b.put("name", f.getName());
                b.put("sizeMb", round2(f.length() / 1024.0 / 1024.0));
                b.put("createdAt", FMT.format(Instant.ofEpochMilli(f.lastModified())));
                b.put("ageHours", Math.round((System.currentTimeMillis() - f.lastModified()) / 360000.0) / 10.0);
                backups.add(b);
            }
        }
        data.put("backups", backups);
        data.put("backupScriptExists", new File(BACKUP_SCRIPT).exists());
        data.put("backupHealthy", !backups.isEmpty() && ((Number) backups.get(0).get("ageHours")).doubleValue() < 48);

        File log = new File("/root/backend.log");
        Map<String, Object> logInfo = new LinkedHashMap<>();
        logInfo.put("exists", log.exists());
        logInfo.put("sizeMb", log.exists() ? round2(log.length() / 1024.0 / 1024.0) : 0);
        data.put("backendLog", logInfo);

        return ApiResponse.ok(data);
    }

    @Scheduled(cron = "0 0 3 * * ?", zone = "Asia/Shanghai")
    public void scheduledBackup() {
        try {
            runBackupScript();
            log.info("定时数据库备份完成");
        } catch (Exception e) {
            log.error("定时数据库备份失败: {}", e.getMessage());
        }
    }

    @PostMapping("/backup")
    @RequirePermission("admin:system:manage")
    public ApiResponse<Map<String, Object>> backup() {
        try {
            String out = runBackupScript();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("success", true);
            data.put("message", "数据库备份完成");
            data.put("output", out);
            return ApiResponse.ok(data);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("备份执行异常：" + e.getMessage());
        }
    }

    private String runBackupScript() throws Exception {
        File script = new File(BACKUP_SCRIPT);
        if (!script.exists()) throw new BusinessException("服务器尚未配置备份脚本");
        {
            Process p = new ProcessBuilder("/bin/bash", BACKUP_SCRIPT)
                    .redirectErrorStream(true).start();
            boolean done = p.waitFor(90, TimeUnit.SECONDS);
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!done) {
                p.destroyForcibly();
                throw new BusinessException("备份超时，请稍后重试");
            }
            if (p.exitValue() != 0) throw new BusinessException("备份失败：" + (out.isEmpty() ? "退出码 " + p.exitValue() : out));
            return out;
        }
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}