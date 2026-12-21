package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阶段 6 集成测试：佣金规则与快照、订单完成生成结算、平台结算入账、
 * 提现申请/驳回/打款、售后退款联动佣金与已结算调整、平台对账、越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase6IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired org.mybatis.spring.SqlSessionTemplate sqlSessionTemplate;

    private String uniq(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private MockHttpSession login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession registerAndLogin(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "Passw0rd123", "nickname", username, "roleType", "BUYER"));
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        return login(username, "Passw0rd123");
    }

    private Object[] setupOpenShop() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String ownerName = uniq("p6owner");
        MockHttpSession owner = registerAndLogin(ownerName);
        mockMvc.perform(post("/api/merchant/apply").session(owner).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("merchantName", "阶段六商家-" + ownerName,
                                "merchantType", "INDIVIDUAL", "contactName", "张三", "contactPhone", "13800138000"))))
                .andExpect(status().isOk());
        MvcResult apps = mockMvc.perform(get("/api/admin/merchant-applications?status=PENDING&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        Long appId = null;
        for (JsonNode n : json(apps).path("data").path("list")) {
            if (ownerName.equals(n.path("applicantUsername").asText())) appId = n.path("id").asLong();
        }
        assertNotNull(appId);
        mockMvc.perform(post("/api/admin/merchant-applications/" + appId + "/approve").session(admin))
                .andExpect(status().isOk());
        MvcResult shopRes = mockMvc.perform(post("/api/merchant/shops").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("shopName", "阶段六店铺-" + ownerName))))
                .andExpect(status().isOk()).andReturn();
        long shopId = json(shopRes).path("data").path("id").asLong();
        mockMvc.perform(post("/api/admin/shops/" + shopId + "/approve").session(admin)).andExpect(status().isOk());
        return new Object[]{owner, shopId, admin};
    }

    private long createFreightTemplate(MockHttpSession owner, long shopId) throws Exception {
        Map<String, Object> ruleAll = new LinkedHashMap<>();
        ruleAll.put("regionCodes", "ALL");
        ruleAll.put("firstUnit", 1);
        ruleAll.put("firstPrice", new BigDecimal("5.00"));
        ruleAll.put("additionalUnit", 1);
        ruleAll.put("additionalPrice", new BigDecimal("2.00"));
        ruleAll.put("freeEnabled", false);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "阶段六按件运费");
        body.put("chargeType", "PIECE");
        body.put("freeEnabled", false);
        body.put("rules", List.of(ruleAll));
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    private long[] publishProduct(MockHttpSession owner, MockHttpSession admin, long shopId, long templateId, String name) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 101);
        req.put("name", name);
        req.put("subtitle", "阶段六测试商品");
        req.put("description", "描述");
        req.put("productType", "PHYSICAL");
        req.put("freightTemplateId", templateId);
        req.put("weightGrams", 500);
        Map<String, Object> sku = new LinkedHashMap<>();
        sku.put("skuCode", "FIN-1");
        sku.put("price", new BigDecimal("19.90"));
        sku.put("initialStock", 10);
        req.put("skus", List.of(sku));
        MvcResult created = mockMvc.perform(post("/api/shops/" + shopId + "/products").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk()).andReturn();
        long spuId = json(created).path("data").path("spu").path("id").asLong();
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk());
        MvcResult detail = mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andExpect(status().isOk()).andReturn();
        long skuId = json(detail).path("data").path("skus").get(0).path("id").asLong();
        return new long[]{spuId, skuId};
    }

    private long createAddress(MockHttpSession buyer) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("receiverName", "王五");
        body.put("phone", "13800138000");
        body.put("provinceCode", "GUANGDONG");
        body.put("province", "广东省");
        body.put("city", "惠州市");
        body.put("district", "惠城区");
        body.put("detail", "江北街道测试路 88 号");
        body.put("isDefault", true);
        MvcResult res = mockMvc.perform(post("/api/addresses").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    private JsonNode createPaidOrder(MockHttpSession buyer, long addressId, long skuId, int qty) throws Exception {
        mockMvc.perform(post("/api/cart/items").session(buyer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + skuId + ",\"quantity\":" + qty + "}"))
                .andExpect(status().isOk());
        MvcResult res = mockMvc.perform(post("/api/orders").session(buyer).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addressId", addressId))))
                .andExpect(status().isOk()).andReturn();
        long orderId = json(res).path("data").path("id").asLong();
        MvcResult paid = mockMvc.perform(post("/api/orders/" + orderId + "/pay/mock").session(buyer))
                .andExpect(status().isOk()).andReturn();
        return json(paid).path("data");
    }

    private JsonNode orderDetail(MockHttpSession buyer, long orderId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/orders/" + orderId).session(buyer))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data");
    }

    private JsonNode applyAfterSale(MockHttpSession buyer, long orderId, long itemId, int qty) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderItemId", itemId);
        body.put("type", "REFUND_ONLY");
        body.put("quantity", qty);
        body.put("reason", "不想要了");
        body.put("description", "阶段六测试退款");
        MvcResult res = mockMvc.perform(post("/api/orders/" + orderId + "/aftersales").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data");
    }

    private Map<String, Object> orderFixture() throws Exception {
        Object[] shop = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) shop[0];
        long shopId = (Long) shop[1];
        MockHttpSession admin = (MockHttpSession) shop[2];
        long templateId = createFreightTemplate(owner, shopId);
        long skuId = publishProduct(owner, admin, shopId, templateId, "阶段六测试商品-" + uniq("p"))[1];
        MockHttpSession buyer = registerAndLogin(uniq("p6buyer"));
        long addressId = createAddress(buyer);
        JsonNode paid = createPaidOrder(buyer, addressId, skuId, 2);
        long orderId = paid.path("id").asLong();
        JsonNode sub = orderDetail(buyer, orderId).path("subOrders").get(0);
        long subId = sub.path("id").asLong();
        long itemId = sub.path("items").get(0).path("id").asLong();
        Map<String, Object> m = new HashMap<>();
        m.put("owner", owner); m.put("shopId", shopId); m.put("admin", admin);
        m.put("buyer", buyer); m.put("orderId", orderId); m.put("subId", subId); m.put("itemId", itemId);
        return m;
    }

    private void deliverAndConfirm(Map<String, Object> f) throws Exception {
        MockHttpSession owner = (MockHttpSession) f.get("owner");
        MockHttpSession buyer = (MockHttpSession) f.get("buyer");
        long shopId = (Long) f.get("shopId");
        long subId = (Long) f.get("subId");
        long itemId = (Long) f.get("itemId");
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF6" + System.nanoTime() + "\",\"items\":[{\"orderItemId\":" + itemId + ",\"quantity\":2}]}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/orders/" + f.get("orderId") + "/confirm-receipt").session(buyer))
                .andExpect(status().isOk());
    }

    @Test
    void commissionSettlementWithdrawalAndReconciliationFlow() throws Exception {
        Map<String, Object> f = orderFixture();
        MockHttpSession owner = (MockHttpSession) f.get("owner");
        MockHttpSession admin = (MockHttpSession) f.get("admin");
        MockHttpSession buyer = (MockHttpSession) f.get("buyer");
        long shopId = (Long) f.get("shopId");
        long orderId = (Long) f.get("orderId");
        long subId = (Long) f.get("subId");

        // 1. 支付成功即生成佣金快照：39.80 * 5% = 1.99
        Map<String, Object> comm = jdbcTemplate.queryForMap("SELECT * FROM order_commission WHERE order_id = ?", orderId);
        assertEquals(0, new BigDecimal("39.80").compareTo((BigDecimal) comm.get("base_amount")));
        assertEquals(0, new BigDecimal("1.99").compareTo((BigDecimal) comm.get("commission_amount")));
        assertEquals("PENDING", comm.get("status"));
        assertNotNull(comm.get("rule_name"));

        // 2. 确认收货后生成待结算单：39.80 + 7.00 - 1.99 = 44.81
        deliverAndConfirm(f);
        MvcResult list = mockMvc.perform(get("/api/admin/finance/settlements?shopId=" + shopId).session(admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode settleRow = json(list).path("data").path("list").get(0);
        long settlementId = settleRow.path("id").asLong();
        assertEquals("PENDING", settleRow.path("status").asText());
        assertEquals(0, new BigDecimal("44.81").compareTo(settleRow.path("settleAmount").decimalValue()));

        // 越权：买家不可访问商家财务接口
        mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(buyer)).andExpect(status().isForbidden());
        // 商家可看账户与结算单
        MvcResult acc0 = mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, new BigDecimal("44.81").compareTo(json(acc0).path("data").path("pendingSettlementAmount").decimalValue()));

        // 3. 平台结算入账
        mockMvc.perform(post("/api/admin/finance/settlements/" + settlementId + "/settle").session(admin))
                .andExpect(status().isOk());
        MvcResult acc1 = mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, new BigDecimal("44.81").compareTo(json(acc1).path("data").path("availableBalance").decimalValue()));
        assertEquals(0, new BigDecimal("44.81").compareTo(json(acc1).path("data").path("totalIncome").decimalValue()));
        assertEquals("SETTLED", jdbcTemplate.queryForObject("SELECT status FROM order_commission WHERE order_id = ?", String.class, orderId));
        // 重复结算被拒绝
        mockMvc.perform(post("/api/admin/finance/settlements/" + settlementId + "/settle").session(admin))
                .andExpect(status().isBadRequest());

        // 4. 提现申请 -> 冻结余额；平台驳回 -> 解冻
        String wdBody = objectMapper.writeValueAsString(Map.of(
                "amount", "10.00", "accountName", "曾测试", "bankName", "招商银行深圳分行", "accountNo", "6225880000001234"));
        MvcResult wdRes = mockMvc.perform(post("/api/shops/" + shopId + "/finance/withdrawals").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(wdBody))
                .andExpect(status().isOk()).andReturn();
        long wdId = json(wdRes).path("data").path("id").asLong();
        assertEquals("PENDING", json(wdRes).path("data").path("status").asText());
        MvcResult acc2 = mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, new BigDecimal("34.81").compareTo(json(acc2).path("data").path("availableBalance").decimalValue()));
        assertEquals(0, new BigDecimal("10.00").compareTo(json(acc2).path("data").path("frozenBalance").decimalValue()));
        mockMvc.perform(post("/api/admin/finance/withdrawals/" + wdId + "/reject").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"账户信息有误\"}"))
                .andExpect(status().isOk());
        MvcResult acc3 = mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, new BigDecimal("44.81").compareTo(json(acc3).path("data").path("availableBalance").decimalValue()));
        assertEquals(0, BigDecimal.ZERO.compareTo(json(acc3).path("data").path("frozenBalance").decimalValue()));

        // 5. 再次申请 20，平台通过打款
        MvcResult wdRes2 = mockMvc.perform(post("/api/shops/" + shopId + "/finance/withdrawals").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "20.00", "accountName", "曾测试", "bankName", "招商银行深圳分行", "accountNo", "6225880000001234"))))
                .andExpect(status().isOk()).andReturn();
        long wdId2 = json(wdRes2).path("data").path("id").asLong();
        mockMvc.perform(post("/api/admin/finance/withdrawals/" + wdId2 + "/approve").session(admin))
                .andExpect(status().isOk());
        // 超额提现被拒绝
        mockMvc.perform(post("/api/shops/" + shopId + "/finance/withdrawals").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", "999.00", "accountName", "曾测试", "bankName", "招商银行", "accountNo", "6225880000001234"))))
                .andExpect(status().isBadRequest());
        MvcResult acc4 = mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, new BigDecimal("24.81").compareTo(json(acc4).path("data").path("availableBalance").decimalValue()));
        assertEquals(0, new BigDecimal("20.00").compareTo(json(acc4).path("data").path("totalWithdrawn").decimalValue()));

        // 流水：结算入账、冻结、驳回解冻、冻结、打款共 5 条
        Integer ledgerCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fund_ledger WHERE shop_id = ?", Integer.class, shopId);
        assertEquals(5, ledgerCount);
        MvcResult ledgerRes = mockMvc.perform(get("/api/shops/" + shopId + "/finance/ledger").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(5, json(ledgerRes).path("data").path("total").asInt());

        // 6. 平台对账：账平
        String today = LocalDate.now().toString();
        MvcResult recon = mockMvc.perform(post("/api/admin/finance/reconciliations/generate").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("startDate", today, "endDate", today))))
                .andExpect(status().isOk()).andReturn();
        JsonNode reconData = json(recon).path("data");
        assertEquals("BALANCED", reconData.path("status").asText());
        assertEquals(0, BigDecimal.ZERO.compareTo(reconData.path("checkDiff").decimalValue()));
        assertTrue(reconData.path("paidAmount").decimalValue().compareTo(new BigDecimal("46.80")) >= 0);
        assertTrue(reconData.path("commissionAmount").decimalValue().compareTo(new BigDecimal("1.99")) >= 0);
        assertTrue(reconData.path("settlementTotal").decimalValue().compareTo(new BigDecimal("44.81")) >= 0);
        assertTrue(reconData.path("detail").size() >= 1);

        // 总览数据
        MvcResult overview = mockMvc.perform(get("/api/admin/finance/overview").session(admin))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(overview).path("data").path("totalCommission").decimalValue().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void refundAdjustsCommissionAndSettledAccount() throws Exception {
        Map<String, Object> f = orderFixture();
        MockHttpSession owner = (MockHttpSession) f.get("owner");
        MockHttpSession admin = (MockHttpSession) f.get("admin");
        MockHttpSession buyer = (MockHttpSession) f.get("buyer");
        long shopId = (Long) f.get("shopId");
        long orderId = (Long) f.get("orderId");
        long itemId = (Long) f.get("itemId");

        deliverAndConfirm(f);
        Long settlementId = jdbcTemplate.queryForObject("SELECT id FROM merchant_settlement WHERE order_id = ?", Long.class, orderId);
        mockMvc.perform(post("/api/admin/finance/settlements/" + settlementId + "/settle").session(admin))
                .andExpect(status().isOk());

        // 仅退款 1 件（19.90）：剩余 19.90 * 5% = 1.00（四舍五入），已退佣金 0.99
        JsonNode as = applyAfterSale(buyer, orderId, itemId, 1);
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as.path("id").asLong() + "/approve").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"remark\":\"同意退款\"}"))
                .andExpect(status().isOk());

        Map<String, Object> comm = jdbcTemplate.queryForMap("SELECT * FROM order_commission WHERE order_id = ?", orderId);
        assertEquals(0, new BigDecimal("0.99").compareTo((BigDecimal) comm.get("refunded_commission_amount")));
        assertEquals(0, new BigDecimal("19.90").compareTo((BigDecimal) comm.get("refunded_base_amount")));
        Map<String, Object> settle = jdbcTemplate.queryForMap("SELECT * FROM merchant_settlement WHERE id = ?", settlementId);
        // 39.80 - 19.90 + 7.00 - 1.00 = 25.90
        assertEquals(0, new BigDecimal("25.90").compareTo((BigDecimal) settle.get("settle_amount")));
        assertEquals(0, new BigDecimal("1.00").compareTo((BigDecimal) settle.get("commission_amount")));
        assertEquals("SETTLED", settle.get("status"));

        // 已结算账户同步扣减 44.81 - 25.90 = 18.91
        Map<String, Object> acc = jdbcTemplate.queryForMap("SELECT * FROM merchant_account WHERE shop_id = ?", shopId);
        assertEquals(0, new BigDecimal("25.90").compareTo((BigDecimal) acc.get("available_balance")));
        Map<String, Object> refundLedger = jdbcTemplate.queryForMap(
                "SELECT * FROM fund_ledger WHERE shop_id = ? AND type = 'REFUND_ADJUSTMENT'", shopId);
        assertEquals(0, new BigDecimal("18.91").compareTo((BigDecimal) refundLedger.get("amount")));
        assertEquals(0, new BigDecimal("-18.91").compareTo((BigDecimal) refundLedger.get("available_change")));
    }

    @Test
    void commissionRulePriorityShopOverridesCategoryAndGlobal() throws Exception {
        Object[] shop = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) shop[0];
        long shopId = (Long) shop[1];
        MockHttpSession admin = (MockHttpSession) shop[2];
        long templateId = createFreightTemplate(owner, shopId);
        long skuId = publishProduct(owner, admin, shopId, templateId, "阶段六规则测试-" + uniq("r"))[1];
        MockHttpSession buyer = registerAndLogin(uniq("p6buyer"));
        long addressId = createAddress(buyer);

        // 新增店铺专属规则 8%（大于默认 5%），应优先命中
        MvcResult ruleRes = mockMvc.perform(post("/api/admin/finance/commission-rules").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "阶段六店铺专属费率", "scopeType", "SHOP", "scopeId", shopId,
                                "rate", "0.0800", "priority", 0, "enabled", true))))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(ruleRes).path("data").path("id").asLong() > 0);
        // 非法费率被拒绝
        mockMvc.perform(post("/api/admin/finance/commission-rules").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "非法费率", "scopeType", "GLOBAL", "rate", "1.5"))))
                .andExpect(status().isBadRequest());

        JsonNode paid = createPaidOrder(buyer, addressId, skuId, 2);
        long orderId = paid.path("id").asLong();
        Map<String, Object> comm = jdbcTemplate.queryForMap("SELECT * FROM order_commission WHERE order_id = ?", orderId);
        assertEquals(0, new BigDecimal("0.0800").compareTo((BigDecimal) comm.get("rate")));
        assertEquals(0, new BigDecimal("3.18").compareTo((BigDecimal) comm.get("commission_amount")));

        // 停用店铺规则后，新订单回落默认 5%
        long ruleId = json(ruleRes).path("data").path("id").asLong();
        mockMvc.perform(put("/api/admin/finance/commission-rules/" + ruleId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "阶段六店铺专属费率", "scopeType", "SHOP", "scopeId", shopId,
                                "rate", "0.0800", "priority", 0, "enabled", false))))
                .andExpect(status().isOk());
        JsonNode paid2 = createPaidOrder(buyer, addressId, skuId, 1);
        Map<String, Object> comm2 = jdbcTemplate.queryForMap("SELECT * FROM order_commission WHERE order_id = ?", paid2.path("id").asLong());
        assertEquals(0, new BigDecimal("0.0500").compareTo((BigDecimal) comm2.get("rate")));
        assertEquals(0, new BigDecimal("1.00").compareTo((BigDecimal) comm2.get("commission_amount")));
    }
}