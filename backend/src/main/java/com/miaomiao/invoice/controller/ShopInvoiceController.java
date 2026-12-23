package com.miaomiao.invoice.controller;

import com.miaomiao.common.ApiResponse;
import com.miaomiao.common.PageResult;
import com.miaomiao.invoice.service.InvoiceService;
import com.miaomiao.security.AuthContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/shops/{shopId}/invoices")
@RequiredArgsConstructor
public class ShopInvoiceController {

    private final InvoiceService invoiceService;

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@PathVariable Long shopId,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(invoiceService.listShop(AuthContext.currentUserId(), shopId, status, page, size));
    }

    @PostMapping("/{id}/issue")
    public ApiResponse<Void> issue(@PathVariable Long shopId, @PathVariable Long id,
                                   @RequestBody Map<String, Object> body) {
        invoiceService.issue(AuthContext.currentUserId(), shopId, id,
                body == null || body.get("invoiceNo") == null ? null : body.get("invoiceNo").toString(),
                body == null || body.get("remark") == null ? null : body.get("remark").toString());
        return ApiResponse.ok(null);
    }
}
