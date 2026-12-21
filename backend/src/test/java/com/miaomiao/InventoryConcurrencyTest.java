package com.miaomiao;

import com.miaomiao.cardkey.entity.CardKey;
import com.miaomiao.cardkey.service.CardKeyService;
import com.miaomiao.common.BusinessException;
import com.miaomiao.inventory.entity.InventoryReservation;
import com.miaomiao.inventory.mapper.InventoryMapper;
import com.miaomiao.inventory.service.InventoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 阶段 2 并发安全测试（真实数据库、真实多线程、非事务回滚，测试结束清理数据）：
 * 1. 高并发预占库存不超卖；
 * 2. 同一业务单号并发预占幂等（只生效一次）；
 * 3. 卡密并发唯一分配（不重复发放）。
 */
@SpringBootTest
class InventoryConcurrencyTest {

    @Autowired
    InventoryService inventoryService;

    @Autowired
    CardKeyService cardKeyService;

    @Autowired
    InventoryMapper inventoryMapper;

    @Autowired
    JdbcTemplate jdbc;

    private long merchantId;
    private long shopId;
    private long spuId;
    private long skuA;
    private long skuB;
    private long skuC;

    private long insertAndReturnKey(String sql, Object... args) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        merchantId = insertAndReturnKey(
                "INSERT INTO merchant(merchant_name, merchant_type, status) VALUES (?, 'INDIVIDUAL', 'NORMAL')",
                "并发测试商家-" + tag);
        shopId = insertAndReturnKey(
                "INSERT INTO shop(merchant_id, shop_name, shop_type, status) VALUES (?, ?, 'THIRD_PARTY', 'OPEN')",
                merchantId, "并发测试店铺-" + tag);
        spuId = insertAndReturnKey("""
                INSERT INTO product_spu(shop_id, merchant_id, category_id, name, product_type,
                                        virtual_delivery_type, auto_delivery, status, approved)
                VALUES (?, ?, 101, ?, 'PHYSICAL', 'NONE', 0, 'ON_SALE', 1)
                """, shopId, merchantId, "并发测试商品-" + tag);
        skuA = insertSku("A-" + tag);
        skuB = insertSku("B-" + tag);
        skuC = insertSku("C-" + tag);
        jdbc.update("UPDATE product_spu SET product_type = 'VIRTUAL', virtual_delivery_type = 'CARD_KEY', auto_delivery = 1 WHERE id = ?", spuId);
        // 库存：A=10，B=5，C=5
        jdbc.update("INSERT INTO sku_inventory(sku_id, available, reserved, sold, frozen) VALUES (?, 10, 0, 0, 0)", skuA);
        jdbc.update("INSERT INTO sku_inventory(sku_id, available, reserved, sold, frozen) VALUES (?, 5, 0, 0, 0)", skuB);
        jdbc.update("INSERT INTO sku_inventory(sku_id, available, reserved, sold, frozen) VALUES (?, 5, 0, 0, 0)", skuC);
    }

    private long insertSku(String code) {
        return insertAndReturnKey(
                "INSERT INTO product_sku(spu_id, sku_code, price, status) VALUES (?, ?, 10.00, 'ACTIVE')",
                spuId, code);
    }

    @AfterEach
    void tearDown() {
        List<Long> skuIds = List.of(skuA, skuB, skuC);
        for (Long skuId : skuIds) {
            jdbc.update("DELETE FROM inventory_flow WHERE sku_id = ?", skuId);
            jdbc.update("DELETE FROM inventory_reservation WHERE sku_id = ?", skuId);
            jdbc.update("DELETE FROM card_key WHERE sku_id = ?", skuId);
            jdbc.update("DELETE FROM sku_inventory WHERE sku_id = ?", skuId);
        }
        jdbc.update("DELETE FROM product_sku WHERE spu_id = ?", spuId);
        jdbc.update("DELETE FROM product_review_record WHERE spu_id = ?", spuId);
        jdbc.update("DELETE FROM product_spu WHERE id = ?", spuId);
        jdbc.update("DELETE FROM shop WHERE id = ?", shopId);
        jdbc.update("DELETE FROM merchant WHERE id = ?", merchantId);
    }

    private <T> List<T> runConcurrently(int threads, java.util.concurrent.Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return task.call();
            }));
        }
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> f : futures) {
            results.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        return results;
    }

    @Test
    void concurrentReserveNeverOversells() throws Exception {
        int threads = 30;
        AtomicInteger seq = new AtomicInteger();
        List<String> results = runConcurrently(threads, () -> {
            long refId = 900_000 + seq.incrementAndGet();
            try {
                InventoryReservation r = inventoryService.reserve(skuA, 1, "TEST", refId, null);
                assertNotNull(r.getId());
                return "OK";
            } catch (BusinessException e) {
                return "FAIL:" + e.getCode() + ":" + e.getMessage();
            }
        });
        long ok = results.stream().filter("OK"::equals).count();
        assertEquals(10, ok, "可售库存 10，只能成功预占 10 次，实际：" + ok + "，失败原因示例："
                + results.stream().filter(s -> !s.equals("OK")).findFirst().orElse("-"));

        var inv = inventoryMapper.findBySkuId(skuA);
        assertEquals(0, inv.getAvailable(), "可售库存应归零且不能为负");
        assertEquals(10, inv.getReserved(), "预占库存应等于成功次数");
        Long reservedRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inventory_reservation WHERE sku_id = ? AND status = 'RESERVED'", Long.class, skuA);
        assertEquals(10L, reservedRows);

        // 逐单确认：预占转已售
        List<InventoryReservation> reservations = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            reservations.addAll(inventoryMapper.findReservationsByRef("TEST", 900_000L + i));
        }
        for (InventoryReservation r : reservations) {
            inventoryService.confirm(r.getId());
            inventoryService.confirm(r.getId()); // 幂等：重复确认不重复扣减
        }
        inv = inventoryMapper.findBySkuId(skuA);
        assertEquals(0, inv.getReserved(), "全部确认后预占应为 0");
        assertEquals(10, inv.getSold(), "已售应等于 10");
        Long flowCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inventory_flow WHERE sku_id = ? AND type = 'CONFIRM'", Long.class, skuA);
        assertEquals(10L, flowCount, "确认流水只能有 10 条（幂等保护）");
    }

    @Test
    void sameRefConcurrentReserveIsIdempotent() throws Exception {
        long refId = 777_777L;
        List<String> results = runConcurrently(8, () -> {
            try {
                inventoryService.reserve(skuB, 1, "TEST", refId, null);
                return "OK";
            } catch (Exception e) {
                return "FAIL";
            }
        });
        Long rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inventory_reservation WHERE sku_id = ? AND ref_type = 'TEST' AND ref_id = ?",
                Long.class, skuB, refId);
        assertEquals(1L, rows, "同一业务单号只能存在一条预占记录");
        var inv = inventoryMapper.findBySkuId(skuB);
        assertEquals(1, inv.getReserved(), "同一业务单号并发只能预占一次");
        assertEquals(4, inv.getAvailable());
        assertTrue(Collections.frequency(results, "OK") >= 1, "至少一个线程成功");
    }

    @Test
    void concurrentCardKeyAllocationIsUnique() throws Exception {
        for (int i = 0; i < 5; i++) {
            String content = "CARD-" + UUID.randomUUID();
            jdbc.update("INSERT INTO card_key(spu_id, sku_id, card_hash, card_content, status) VALUES (?, ?, ?, ?, 'AVAILABLE')",
                    spuId, skuC, CardKeyService.sha256(content), content);
        }
        AtomicInteger seq = new AtomicInteger();
        List<String> results = runConcurrently(12, () -> {
            long refId = 1000 + seq.incrementAndGet();
            try {
                CardKey key = cardKeyService.allocateOne(skuC, "TEST", refId);
                return "OK:" + key.getId();
            } catch (BusinessException e) {
                return "FAIL:" + e.getCode();
            }
        });
        List<String> okResults = results.stream().filter(s -> s.startsWith("OK:")).toList();
        assertEquals(5, okResults.size(), "5 张卡密只能分配成功 5 次，结果：" + results);
        Set<String> distinctIds = new HashSet<>(okResults);
        assertEquals(5, distinctIds.size(), "分配出去的卡密不能重复");
        Long used = jdbc.queryForObject(
                "SELECT COUNT(*) FROM card_key WHERE sku_id = ? AND status = 'USED'", Long.class, skuC);
        assertEquals(5L, used);
        Long available = jdbc.queryForObject(
                "SELECT COUNT(*) FROM card_key WHERE sku_id = ? AND status = 'AVAILABLE'", Long.class, skuC);
        assertEquals(0L, available);
    }
}