package com.miaomiao.cardkey.service;

import com.miaomiao.audit.service.AuditService;
import com.miaomiao.cardkey.entity.CardKey;
import com.miaomiao.cardkey.mapper.CardKeyMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.common.WebUtils;
import com.miaomiao.product.entity.ProductSku;
import com.miaomiao.product.entity.ProductSpu;
import com.miaomiao.product.mapper.ProductMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 卡密库存：批量导入（SHA-256 去重）、作废、并发安全的唯一分配。
 */
@Service
@RequiredArgsConstructor
public class CardKeyService {

    public static final int MAX_IMPORT_BATCH = 5000;

    private final CardKeyMapper cardKeyMapper;
    private final ProductMapper productMapper;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public static String sha256(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 批量导入卡密：按 sku 去重，已存在的跳过 */
    @Transactional
    public Map<String, Object> importCards(Long operatorId, Long spuId, Long skuId, List<String> rawLines) {
        ProductSpu spu = requireVirtualCardSpu(spuId);
        ProductSku sku = requireSkuOfSpu(skuId, spuId);
        if (rawLines == null || rawLines.isEmpty()) {
            throw new BusinessException("卡密内容不能为空");
        }
        List<String> lines = new ArrayList<>();
        int invalid = 0;
        for (String raw : rawLines) {
            if (raw == null) {
                invalid++;
                continue;
            }
            String line = raw.replace("\r", "").trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.length() > 1000) {
                invalid++;
                continue;
            }
            for (String part : splitPastedCodes(line)) {
                if (part.length() > 1000) {
                    invalid++;
                } else {
                    lines.add(part);
                }
            }
        }
        if (lines.isEmpty()) {
            throw new BusinessException("没有有效的卡密内容");
        }
        if (lines.size() > MAX_IMPORT_BATCH) {
            throw new BusinessException("单次最多导入 " + MAX_IMPORT_BATCH + " 条卡密");
        }
        int imported = 0;
        int duplicated = 0;
        Set<String> seenInBatch = new HashSet<>();
        for (String line : lines) {
            String hash = sha256(line);
            if (!seenInBatch.add(hash)) {
                duplicated++;
                continue;
            }
            CardKey key = new CardKey();
            key.setSpuId(spu.getId());
            key.setSkuId(sku.getId());
            key.setCardHash(hash);
            key.setCardContent(line);
            key.setStatus("AVAILABLE");
            key.setCreatedBy(operatorId);
            int rows = cardKeyMapper.insertIgnore(key);
            if (rows == 1) {
                imported++;
            } else {
                duplicated++;
            }
        }
        auditService.record("CARD_KEY_IMPORT", "CARD_KEY", sku.getId(),
                "spuId=" + spuId + ", skuId=" + skuId + ", imported=" + imported
                        + ", duplicated=" + duplicated + ", invalid=" + invalid, WebUtils.currentIp());
        long available = cardKeyMapper.countBySkuAndStatus(skuId, "AVAILABLE");
        refreshReviewReason(spuId, skuId, available);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("submitted", rawLines.size());
        result.put("imported", imported);
        result.put("duplicated", duplicated);
        result.put("invalid", invalid);
        result.put("available", available);
        return result;
    }

    public Map<String, Object> listCards(Long spuId, Long skuId, String status, int page, int size) {
        ProductSpu spu = requireVirtualCardSpu(spuId);
        requireSkuOfSpu(skuId, spuId);
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String st = status == null || status.isBlank() ? null : status.toUpperCase();
        List<CardKey> list = cardKeyMapper.list(spu.getId(), skuId, st, (safePage - 1) * safeSize, safeSize);
        long total = cardKeyMapper.countBySpuSku(spu.getId(), skuId, st);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("available", cardKeyMapper.countBySpuSku(spu.getId(), skuId, "AVAILABLE"));
        stats.put("used", cardKeyMapper.countBySpuSku(spu.getId(), skuId, "USED"));
        stats.put("void", cardKeyMapper.countBySpuSku(spu.getId(), skuId, "VOID"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("list", list);
        result.put("stats", stats);
        return result;
    }

    @Transactional
    public void voidCard(Long spuId, Long skuId, Long cardId) {
        requireVirtualCardSpu(spuId);
        requireSkuOfSpu(skuId, spuId);
        CardKey card = cardKeyMapper.findById(cardId);
        if (card == null || !card.getSpuId().equals(spuId) || !card.getSkuId().equals(skuId)) {
            throw new BusinessException("卡密不存在");
        }
        if (cardKeyMapper.casMarkVoid(cardId) == 0) {
            throw new BusinessException(409, "仅可用状态的卡密可以作废");
        }
        refreshReviewReason(spuId, skuId, cardKeyMapper.countBySkuAndStatus(skuId, "AVAILABLE"));
        auditService.record("CARD_KEY_VOID", "CARD_KEY", cardId, "spuId=" + spuId + ", skuId=" + skuId,
                WebUtils.currentIp());
    }

    /**
     * 分配一张卡密给业务单据（订单发货）。使用当前读 + CAS，保证同一张卡密只会被分配一次。
     * 已有分配记录时直接复用，重复调用不会重复发放。
     */
    @Transactional
    public CardKey allocateOne(Long skuId, String refType, Long refId) {
        List<CardKey> allocated = cardKeyMapper.findByRef(skuId, refType, refId);
        if (!allocated.isEmpty()) {
            return allocated.get(0);
        }
        Long id = cardKeyMapper.lockOneAvailableId(skuId);
        if (id == null) {
            throw new BusinessException(409, "卡密库存不足");
        }
        if (cardKeyMapper.casMarkUsed(id, refType, refId) == 0) {
            // 极端情况：被其他事务占用，重试一次
            Long retryId = cardKeyMapper.lockOneAvailableId(skuId);
            if (retryId == null || cardKeyMapper.casMarkUsed(retryId, refType, refId) == 0) {
                throw new BusinessException(409, "卡密库存不足");
            }
            return cardKeyMapper.findById(retryId);
        }
        return cardKeyMapper.findById(id);
    }

    /** 为一个订单项分配多张卡密（同一订单项数量 > 1 时使用不同 refId 后缀由调用方保证） */
    public List<CardKey> allocateMany(Long skuId, int quantity, String refType, Long refId) {
        List<CardKey> result = new ArrayList<>();
        for (int i = 0; i < quantity; i++) {
            final int index = i;
            CardKey card = transactionTemplate.execute(status ->
                    allocateWithRef(skuId, refType, refId, index));
            if (card == null) {
                throw new BusinessException(409, "卡密库存不足");
            }
            result.add(card);
        }
        return result;
    }

    private CardKey allocateWithRef(Long skuId, String refType, Long refId, int index) {
        Long id = cardKeyMapper.lockOneAvailableId(skuId);
        if (id == null) {
            throw new BusinessException(409, "卡密库存不足");
        }
        if (cardKeyMapper.casMarkUsed(id, refType, refId) == 0) {
            throw new BusinessException(409, "卡密库存不足");
        }
        return cardKeyMapper.findById(id);
    }

    public long countAvailable(Long skuId) {
        return cardKeyMapper.countBySkuAndStatus(skuId, "AVAILABLE");
    }

    /**
     * 兼容商家把多条卡密连续粘贴在同一行：先按常见分隔符拆分，再识别重复的卡密前缀。
     * 例如 TEST-CARD-001TEST-CARD-002 会拆成两条，避免三张卡密合并成一条发出。
     */
    private List<String> splitPastedCodes(String line) {
        List<String> parts = new ArrayList<>();
        for (String piece : line.split("[\\t;|,，；]+")) {
            String value = piece.trim();
            if (value.isEmpty()) continue;
            parts.addAll(splitRepeatedPrefix(value));
        }
        return parts.isEmpty() ? List.of(line) : parts;
    }

    private List<String> splitRepeatedPrefix(String value) {
        int max = Math.min(32, value.length() / 2);
        for (int len = max; len >= 6; len--) {
            String prefix = value.substring(0, len);
            if (!prefix.matches("[\\p{L}\\p{N}]+(?:[-_][\\p{L}\\p{N}]+)*[-_]")) continue;
            int second = value.indexOf(prefix, len);
            if (second < len) continue;
            List<String> result = new ArrayList<>();
            int from = 0;
            int next = second;
            while (next > 0) {
                result.add(value.substring(from, next));
                from = next;
                next = value.indexOf(prefix, from + len);
            }
            result.add(value.substring(from));
            if (result.size() > 1) return result;
        }
        return List.of(value);
    }

    /** 卡密导入/作废后，同步人工复核原因里的库存数量。 */
    private void refreshReviewReason(Long spuId, Long skuId, long available) {
        String reason = available > 0
                ? "已导入 " + available + " 张可用卡密，等待人工复核（系统已校验库存）"
                : "卡密/兑换码商品需至少导入 1 张可用卡密后才能上架";
        productMapper.updatePendingReviewReason(spuId, reason);
        productMapper.updatePendingRevisionReason(spuId, reason);
    }

    private ProductSpu requireVirtualCardSpu(Long spuId) {
        ProductSpu spu = productMapper.findSpuById(spuId);
        if (spu == null) {
            throw new BusinessException("商品不存在");
        }
        boolean virtualCard = "VIRTUAL".equals(spu.getProductType())
                && ("CARD_KEY".equals(spu.getVirtualDeliveryType()) || "REDEEM_CODE".equals(spu.getVirtualDeliveryType()));
        // 实物改虚拟卡密的待审改版：SPU 暂时仍是实物，但必须允许商家给待审 SKU 补卡密，否则审核永远无法通过
        boolean pendingVirtualCard = productMapper.countPendingVirtualCardRevision(spuId) > 0;
        if (!virtualCard && !pendingVirtualCard) {
            throw new BusinessException("仅虚拟商品（或待审核的实物改卡密改版）支持卡密库存");
        }
        return spu;
    }

    private ProductSku requireSkuOfSpu(Long skuId, Long spuId) {
        ProductSku sku = productMapper.findSkuById(skuId);
        if (sku == null || !sku.getSpuId().equals(spuId)) {
            throw new BusinessException("SKU 不存在或不属于该商品");
        }
        return sku;
    }
}