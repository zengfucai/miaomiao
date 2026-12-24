package com.miaomiao.file.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.BusinessException;
import com.miaomiao.fulfillment.service.FulfillmentService;
import com.miaomiao.security.AuthContext;
import com.miaomiao.security.PublicApi;
import com.miaomiao.shop.service.ShopAccessService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 商品图片上传与公开访问。
 * 上传文件保存在服务器本地持久化目录（部署目录之外，不会被前端部署覆盖）。
 */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private static final long MAX_SIZE = 5L * 1024 * 1024;
    private static final long MAX_DIGITAL_SIZE = 50L * 1024 * 1024;
    private static final Pattern SAFE_NAME = Pattern.compile("^[a-f0-9-]{36}\\.(jpg|png|gif|webp)$");
    private static final java.util.Set<String> DIGITAL_EXTENSIONS = java.util.Set.of(
            "pdf", "zip", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "mp4", "mp3", "jpg", "png");

    private final Path uploadDir;
    private final FulfillmentService fulfillmentService;
    private final ShopAccessService shopAccess;

    public FileController(@Value("${miaomiao.upload.dir:/var/lib/miaomiao/uploads}") String uploadDir,
                          FulfillmentService fulfillmentService,
                          ShopAccessService shopAccess) {
        this.uploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.fulfillmentService = fulfillmentService;
        this.shopAccess = shopAccess;
    }

    @PostMapping("/images")
    public ApiResponse<Map<String, Object>> uploadImage(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的图片");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BusinessException("图片大小不能超过 5MB");
        }
        byte[] head;
        try (var in = file.getInputStream()) {
            head = in.readNBytes(16);
        } catch (IOException e) {
            throw new BusinessException("图片读取失败，请重试");
        }
        String ext = detectExtension(head);
        if (ext == null) {
            throw new BusinessException("仅支持 JPG、PNG、GIF、WebP 格式的图片");
        }
        String filename = UUID.randomUUID() + "." + ext;
        Path dir = uploadDir.resolve("images");
        try {
            Files.createDirectories(dir);
            try (var in = file.getInputStream()) {
                Files.copy(in, dir.resolve(filename), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new BusinessException(500, "图片保存失败，请稍后重试");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("url", "/api/files/images/" + filename);
        res.put("name", filename);
        res.put("size", file.getSize());
        return ApiResponse.ok(res);
    }

    /** 商家上传数字文件，存入私有目录；数据库只保存 storageKey，不暴露公开地址 */
    @PostMapping("/digital")
    public ApiResponse<Map<String, Object>> uploadDigitalFile(@RequestParam("file") MultipartFile file,
                                                               @RequestParam Long shopId) {
        shopAccess.requireShopPermission(AuthContext.currentUserId(), shopId, "shop:product:manage");
        if (file == null || file.isEmpty()) throw new BusinessException("请选择要上传的数字文件");
        if (file.getSize() > MAX_DIGITAL_SIZE) throw new BusinessException("数字文件大小不能超过 50MB");
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String safeOriginal = Paths.get(original).getFileName().toString();
        int dot = safeOriginal.lastIndexOf('.');
        String ext = dot < 0 ? "" : safeOriginal.substring(dot + 1).toLowerCase();
        if (!DIGITAL_EXTENSIONS.contains(ext)) {
            throw new BusinessException("仅支持 PDF、ZIP、TXT、Office 文档、CSV、MP4、MP3、JPG、PNG 文件");
        }
        String storageKey = shopId + "/" + UUID.randomUUID() + "." + ext;
        Path dir = uploadDir.resolve("private").resolve(String.valueOf(shopId)).normalize();
        Path target = dir.resolve(storageKey.substring(storageKey.indexOf('/') + 1)).normalize();
        if (!target.startsWith(uploadDir.resolve("private"))) throw new BusinessException("文件路径不合法");
        try {
            Files.createDirectories(dir);
            try (var in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new BusinessException(500, "数字文件保存失败，请稍后重试");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("storageKey", storageKey);
        res.put("name", safeOriginal);
        res.put("size", file.getSize());
        return ApiResponse.ok(res);
    }

    @PublicApi
    @GetMapping("/images/{name}")
    public ResponseEntity<Resource> getImage(@PathVariable String name) {
        if (name == null || !SAFE_NAME.matcher(name).matches()) {
            return ResponseEntity.notFound().build();
        }
        Path file = uploadDir.resolve("images").resolve(name).normalize();
        if (!file.startsWith(uploadDir) || !Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        MediaType type = mediaType(name);
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(new FileSystemResource(file));
    }

    /** 一次性临时令牌下载；令牌 5 分钟过期，使用后立即作废 */
    @PublicApi
    @GetMapping("/private/{token}")
    public ResponseEntity<Resource> downloadPrivate(@PathVariable String token) {
        Map<String, Object> row = fulfillmentService.resolveDigitalFileToken(token);
        if (row == null) return ResponseEntity.notFound().build();
        String key = String.valueOf(row.get("storageKey")).trim();
        while (key.startsWith("/")) key = key.substring(1);
        Path privateDir = uploadDir.resolve("private").normalize();
        Path file = privateDir.resolve(key).normalize();
        if (!file.startsWith(privateDir) || !Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        String filename = file.getFileName().toString();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(file));
    }

    private static String detectExtension(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) {
            return "png";
        }
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') {
            return "gif";
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "webp";
        }
        return null;
    }

    private static MediaType mediaType(String name) {
        if (name.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (name.endsWith(".gif")) return MediaType.IMAGE_GIF;
        if (name.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        return MediaType.IMAGE_JPEG;
    }
}