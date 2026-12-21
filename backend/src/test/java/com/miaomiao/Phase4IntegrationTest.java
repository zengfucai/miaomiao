package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.order.service.OrderService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 4 集成测试：收货地址、结算预览、多店铺拆单快照、库存预占/确认/释放、
 * 模拟支付、线下转账审核（驳回/重提/通过）、卡密发放、超时取消、越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase4IntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    OrderService orderService;
    @Autowired
    org.mybatis.spring.SqlSessionTemplate sqlSessionTemplate;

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
        String ownerName = uniq("p4owner");
        MockHttpSession owner = registerAndLogin(ownerName);
        String applyBody = objectMapper.writeValueAsString(Map.of(
                "merchantName", "阶段四商家-" + ownerName, "merchantType", "INDIVIDUAL",
                "contactName", "张三", "contactPhone", "13800138000"));
        mockMvc.perform(post("/api/merchant/apply").session(owner)
                .contentType(MediaType.APPLICATION_JSON).content(applyBody)).andExpect(status().isOk());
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
                        .content(objectMapper.writeValueAsString(Map.of("shopName", "阶段四店铺-" + ownerName))))
                .andExpect(status().isOk()).andReturn();
        long shopId = json(shopRes).path("data").path("id").asLong();
        mockMvc.perform(post("/api/admin/shops/" + shopId + "/approve").session(admin))
                .andExpect(status().isOk());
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
        body.put("name", "阶段四按件运费");
        body.put("chargeType", "PIECE");
        body.put("freeEnabled", true);
        body.put("freeAmount", new BigDecimal("99.00"));
        body.put("rules", List.of(ruleAll));
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    /** 创建并上架实体商品：红 19.90 库存 10；蓝 29.90 库存 5 → [spuId, redSkuId, blueSkuId] */
    private long[] publishPhysicalProduct(MockHttpSession owner, MockHttpSession admin, long shopId,
                                          long templateId, String name) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 101);
        req.put("name", name);
        req.put("subtitle", "阶段四测试商品");
        req.put("description", "描述");
        req.put("productType", "PHYSICAL");
        req.put("freightTemplateId", templateId);
        req.put("weightGrams", 500);
        req.put("specDefs", List.of(Map.of("name", "颜色", "values", List.of("红", "蓝"))));
        Map<String, Object> red = new LinkedHashMap<>();
        red.put("skuCode", "RED-1");
        red.put("spec", Map.of("颜色", "红"));
        red.put("price", new BigDecimal("19.90"));
        red.put("originalPrice", new BigDecimal("29.90"));
        red.put("initialStock", 10);
        Map<String, Object> blue = new LinkedHashMap<>();
        blue.put("skuCode", "BLUE-1");
        blue.put("spec", Map.of("颜色", "蓝"));
        blue.put("price", new BigDecimal("29.90"));
        blue.put("initialStock", 5);
        req.put("skus", List.of(red, blue));
        MvcResult created = mockMvc.perform(post("/api/shops/" + shopId + "/products").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk()).andReturn();
        long spuId = json(created).path("data").path("spu").path("id").asLong();
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk());
        MvcResult detail = mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andExpect(status().isOk()).andReturn();
        long redSku = 0, blueSku = 0;
        for (JsonNode s : json(detail).path("data").path("skus")) {
            if ("RED-1".equals(s.path("skuCode").asText())) redSku = s.path("id").asLong();
            if ("BLUE-1".equals(s.path("skuCode").asText())) blueSku = s.path("id").asLong();
        }
        return new long[]{spuId, redSku, blueSku};
    }

    /** 创建并上架卡密虚拟商品（库存 5，导入 3 张卡密）→ [spuId, skuId] */
    private long[] publishCardProduct(MockHttpSession owner, MockHttpSession admin, long shopId, String name,
                                      String cardPrefix) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 502);
        req.put("name", name);
        req.put("productType", "VIRTUAL");
        req.put("virtualDeliveryType", "CARD_KEY");
        req.put("autoDelivery", true);
        Map<String, Object> sku = new LinkedHashMap<>();
        sku.put("skuCode", "VIP-MONTH");
        sku.put("price", new BigDecimal("12.00"));
        sku.put("initialStock", 5);
        req.put("skus", List.of(sku));
        MvcResult created = mockMvc.perform(post("/api/shops/" + shopId + "/products").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk()).andReturn();
        long spuId = json(created).path("data").path("spu").path("id").asLong();
        MvcResult detail = mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andExpect(status().isOk()).andReturn();
        long skuId = json(detail).path("data").path("skus").get(0).path("id").asLong();
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isOk());
        String cards = cardPrefix + "-001\n" + cardPrefix + "-002\n" + cardPrefix + "-003";
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/skus/" + skuId + "/cards/import")
                        .session(owner).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cards", cards))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk());
        return new long[]{spuId, skuId};
    }

    private long createAddress(MockHttpSession buyer, String name, boolean isDefault) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("receiverName", name);
        body.put("phone", "13800138000");
        body.put("provinceCode", "GUANGDONG");
        body.put("province", "广东省");
        body.put("city", "惠州市");
        body.put("district", "惠城区");
        body.put("detail", "江北街道测试路 88 号");
        body.put("isDefault", isDefault);
        MvcResult res = mockMvc.perform(post("/api/addresses").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    private void addCart(MockHttpSession buyer, long skuId, int quantity) throws Exception {
        mockMvc.perform(post("/api/cart/items").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + skuId + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
    }

    private JsonNode createOrder(MockHttpSession buyer, long addressId, String remark) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("addressId", addressId);
        if (remark != null) body.put("buyerRemark", remark);
        MvcResult res = mockMvc.perform(post("/api/orders").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data");
    }

    private void assertStock(long skuId, int available, int reserved, int sold) {
        Map<String, Object> inv = jdbcTemplate.queryForMap(
                "SELECT available, reserved, sold FROM sku_inventory WHERE sku_id = ?", skuId);
        assertEquals(available, ((Number) inv.get("available")).intValue(), "available");
        assertEquals(reserved, ((Number) inv.get("reserved")).intValue(), "reserved");
        assertEquals(sold, ((Number) inv.get("sold")).intValue(), "sold");
    }

    // ------------------------------------------------------------------

    @Test
    void addressCrudDefaultAndIsolation() throws Exception {
        MockHttpSession buyer = registerAndLogin(uniq("p4addr"));
        MockHttpSession other = registerAndLogin(uniq("p4other"));

        mockMvc.perform(get("/api/addresses")).andExpect(status().isUnauthorized());

        long a1 = createAddress(buyer, "张三", false);
        long a2 = createAddress(buyer, "李四", true);
        MvcResult list = mockMvc.perform(get("/api/addresses").session(buyer))
                .andExpect(status().isOk()).andReturn();
        JsonNode arr = json(list).path("data");
        assertEquals(2, arr.size());
        assertEquals(a2, arr.get(0).path("id").asLong());
        assertTrue(arr.get(0).path("isDefault").asBoolean());
        assertFalse(arr.get(1).path("isDefault").asBoolean());

        // 设为默认后唯一默认切换
        mockMvc.perform(post("/api/addresses/" + a1 + "/default").session(buyer)).andExpect(status().isOk());
        Long buyerId = ((Number) buyer.getAttribute("userId")).longValue();
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_address WHERE user_id = ? AND is_default = 1",
                Integer.class, buyerId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_address WHERE id = ? AND is_default = 1",
                Integer.class, a1));

        // 越权不可修改/删除他人地址
        mockMvc.perform(put("/api/addresses/" + a1).session(other).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/addresses/" + a1).session(other)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/addresses/" + a1 + "/default").session(other)).andExpect(status().isNotFound());

        // 校验
        mockMvc.perform(post("/api/addresses").session(buyer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverName\":\"张三\",\"phone\":\"123\",\"province\":\"广东省\",\"city\":\"惠州市\",\"detail\":\"测试地址 123 号\"}"))
                .andExpect(status().isBadRequest());

        // 删除默认地址后自动提升另一个为默认
        mockMvc.perform(delete("/api/addresses/" + a1).session(buyer)).andExpect(status().isOk());
        MvcResult after = mockMvc.perform(get("/api/addresses").session(buyer)).andExpect(status().isOk()).andReturn();
        JsonNode arr2 = json(after).path("data");
        assertEquals(1, arr2.size());
        assertEquals(a2, arr2.get(0).path("id").asLong());
        assertTrue(arr2.get(0).path("isDefault").asBoolean());
    }

    @Test
    void previewAndCreateMultiShopOrderSnapshotReserveCancel() throws Exception {
        Object[] ctxA = setupOpenShop();
        MockHttpSession ownerA = (MockHttpSession) ctxA[0];
        long shopA = (Long) ctxA[1];
        MockHttpSession admin = (MockHttpSession) ctxA[2];
        long tplA = createFreightTemplate(ownerA, shopA);
        long[] pA = publishPhysicalProduct(ownerA, admin, shopA, tplA, uniq("阶段四实体"));

        Object[] ctxB = setupOpenShop();
        MockHttpSession ownerB = (MockHttpSession) ctxB[0];
        long shopB = (Long) ctxB[1];
        long[] pB = publishCardProduct(ownerB, admin, shopB, uniq("阶段四卡密"), uniq("P4CARD"));

        MockHttpSession buyer = registerAndLogin(uniq("p4buyer"));
        long addrId = createAddress(buyer, "王五", true);

        addCart(buyer, pA[1], 2); // 19.90 * 2 = 39.80，运费 5 + 2 = 7.00
        addCart(buyer, pB[1], 1); // 12.00 虚拟不计运费

        // 结算预览
        MvcResult preview = mockMvc.perform(post("/api/orders/preview").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("addressId", addrId))))
                .andExpect(status().isOk()).andReturn();
        JsonNode pd = json(preview).path("data");
        assertEquals(2, pd.path("shopCount").asInt());
        assertEquals(0, new BigDecimal("51.80").compareTo(new BigDecimal(pd.path("totalGoodsAmount").asText())));
        assertEquals(0, new BigDecimal("7.00").compareTo(new BigDecimal(pd.path("totalFreightAmount").asText())));
        assertEquals(0, new BigDecimal("58.80").compareTo(new BigDecimal(pd.path("payableAmount").asText())));
        assertEquals("GUANGDONG", pd.path("regionCode").asText());

        // 生成订单
        JsonNode order = createOrder(buyer, addrId, "请尽快发货");
        assertEquals("PENDING_PAYMENT", order.path("status").asText());
        assertEquals(2, order.path("subOrders").size());
        assertEquals(0, new BigDecimal("58.80").compareTo(new BigDecimal(order.path("payableAmount").asText())));
        assertEquals("王五", order.path("receiver").path("name").asText());
        assertEquals("请尽快发货", order.path("buyerRemark").asText());
        assertEquals(1, order.path("statusLogs").size());
        // 子订单按店铺拆分，金额与快照正确
        for (JsonNode sub : order.path("subOrders")) {
            if (sub.path("shopId").asLong() == shopA) {
                assertEquals(0, new BigDecimal("39.80").compareTo(new BigDecimal(sub.path("goodsAmount").asText())));
                assertEquals(0, new BigDecimal("7.00").compareTo(new BigDecimal(sub.path("freightAmount").asText())));
                assertEquals(0, new BigDecimal("46.80").compareTo(new BigDecimal(sub.path("payableAmount").asText())));
                JsonNode item = sub.path("items").get(0);
                assertEquals(0, new BigDecimal("19.90").compareTo(new BigDecimal(item.path("unitPrice").asText())));
                assertEquals(2, item.path("quantity").asInt());
                assertTrue(item.path("spuName").asText().startsWith("阶段四实体"));
            } else {
                assertEquals(shopB, sub.path("shopId").asLong());
                assertEquals(0, new BigDecimal("12.00").compareTo(new BigDecimal(sub.path("payableAmount").asText())));
            }
        }
        // 库存已预占、购物车已清除
        assertStock(pA[1], 8, 2, 0);
        assertStock(pB[1], 4, 1, 0);
        mockMvc.perform(get("/api/orders").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].shopCount").value(2));
        mockMvc.perform(get("/api/cart").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(0));

        // 越权查看/取消他人订单
        MockHttpSession other = registerAndLogin(uniq("p4other"));
        long orderId = order.path("id").asLong();
        mockMvc.perform(get("/api/orders/" + orderId).session(other)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/orders/" + orderId + "/cancel").session(other)).andExpect(status().isNotFound());

        // 买家取消 → 释放预占、子订单取消、状态日志
        MvcResult cancelled = mockMvc.perform(post("/api/orders/" + orderId + "/cancel").session(buyer))
                .andExpect(status().isOk()).andReturn();
        JsonNode c = json(cancelled).path("data");
        assertEquals("CANCELLED", c.path("status").asText());
        assertEquals(2, c.path("statusLogs").size());
        for (JsonNode sub : c.path("subOrders")) assertEquals("CANCELLED", sub.path("status").asText());
        assertStock(pA[1], 10, 0, 0);
        assertStock(pB[1], 5, 0, 0);

        // 取消后不可支付、不可重复取消
        mockMvc.perform(post("/api/orders/" + orderId + "/pay/mock").session(buyer)).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/orders/" + orderId + "/cancel").session(buyer)).andExpect(status().isBadRequest());
    }

    @Test
    void mockPaymentConfirmsStockAndAllocatesCardKey() throws Exception {
        Object[] ctxA = setupOpenShop();
        MockHttpSession ownerA = (MockHttpSession) ctxA[0];
        long shopA = (Long) ctxA[1];
        MockHttpSession admin = (MockHttpSession) ctxA[2];
        long tplA = createFreightTemplate(ownerA, shopA);
        long[] pA = publishPhysicalProduct(ownerA, admin, shopA, tplA, uniq("阶段四支付实体"));

        Object[] ctxB = setupOpenShop();
        MockHttpSession ownerB = (MockHttpSession) ctxB[0];
        long shopB = (Long) ctxB[1];
        long[] pB = publishCardProduct(ownerB, admin, shopB, uniq("阶段四支付卡密"), uniq("PAYCARD"));

        MockHttpSession buyer = registerAndLogin(uniq("p4pay"));
        long addrId = createAddress(buyer, "赵六", true);
        addCart(buyer, pA[1], 1);
        addCart(buyer, pB[1], 2); // 2 张卡密
        JsonNode order = createOrder(buyer, addrId, null);
        long orderId = order.path("id").asLong();
        assertStock(pA[1], 9, 1, 0);
        assertStock(pB[1], 3, 2, 0);

        // 未支付时线下信息接口可用
        mockMvc.perform(get("/api/payments/offline-info").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountNo").isNotEmpty());

        // 模拟支付
        MvcResult paidRes = mockMvc.perform(post("/api/orders/" + orderId + "/pay/mock").session(buyer))
                .andExpect(status().isOk()).andReturn();
        JsonNode paid = json(paidRes).path("data");
        assertEquals("PAID", paid.path("status").asText());
        assertEquals("MOCK", paid.path("paymentMethod").asText());
        assertFalse(paid.path("paidAt").isNull());
        assertEquals(0, new BigDecimal(paid.path("payableAmount").asText())
                .compareTo(new BigDecimal(paid.path("paidAmount").asText())));
        for (JsonNode sub : paid.path("subOrders")) assertEquals("PAID", sub.path("status").asText());
        assertEquals(1, paid.path("payments").size());
        assertEquals("SUCCESS", paid.path("payments").get(0).path("status").asText());
        // 库存确认：预占转已售；卡密分配 2 张且内容可见
        assertStock(pA[1], 9, 0, 1);
        assertStock(pB[1], 3, 0, 2);
        int cardsFound = 0;
        for (JsonNode sub : paid.path("subOrders")) {
            for (JsonNode item : sub.path("items")) {
                if ("VIRTUAL".equals(item.path("productType").asText())) {
                    assertEquals(2, item.path("cards").size());
                    for (JsonNode card : item.path("cards")) {
                        assertTrue(card.path("cardContent").asText().startsWith("PAYCARD"));
                    }
                    cardsFound = item.path("cards").size();
                }
            }
        }
        assertEquals(2, cardsFound);
        // 重复支付被拒绝
        mockMvc.perform(post("/api/orders/" + orderId + "/pay/mock").session(buyer)).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/orders/" + orderId + "/cancel").session(buyer)).andExpect(status().isBadRequest());
        // 已支付后支付单与卡密不重复
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_card WHERE order_id = ?", Integer.class, orderId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM card_key WHERE ref_type = 'ORDER_ITEM' AND ref_id IN " +
                        "(SELECT id FROM order_item WHERE order_id = ? AND sku_id = ?) AND status = 'USED'",
                Integer.class, orderId, pB[1]));
    }

    @Test
    void offlineTransferSubmitRejectResubmitApprove() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tpl = createFreightTemplate(owner, shopId);
        long[] p = publishPhysicalProduct(owner, admin, shopId, tpl, uniq("阶段四转账实体"));

        MockHttpSession buyer = registerAndLogin(uniq("p4offline"));
        long addrId = createAddress(buyer, "孙七", true);
        addCart(buyer, p[2], 1); // 蓝色 29.90 + 运费 5.00 = 34.90
        JsonNode order = createOrder(buyer, addrId, null);
        long orderId = order.path("id").asLong();
        assertEquals(0, new BigDecimal("34.90").compareTo(new BigDecimal(order.path("payableAmount").asText())));
        assertStock(p[2], 4, 1, 0);

        // 普通买家无权访问平台审核接口
        mockMvc.perform(get("/api/admin/payments/offline").session(buyer)).andExpect(status().isForbidden());

        // 金额不一致被拒绝
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("payerName", "孙七");
        bad.put("transferNo", "TXN-BAD-001");
        bad.put("amount", new BigDecimal("30.00"));
        mockMvc.perform(post("/api/orders/" + orderId + "/pay/offline").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(bad)))
                .andExpect(status().isBadRequest());

        // 提交线下转账凭证
        Map<String, Object> sub = new LinkedHashMap<>();
        sub.put("payerName", "孙七");
        sub.put("transferNo", "TXN-OFF-001");
        sub.put("remark", "工商银行手机银行转账");
        sub.put("amount", new BigDecimal("34.90"));
        MvcResult submitted = mockMvc.perform(post("/api/orders/" + orderId + "/pay/offline").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(sub)))
                .andExpect(status().isOk()).andReturn();
        JsonNode sd = json(submitted).path("data");
        assertEquals("PAYMENT_REVIEW", sd.path("status").asText());
        assertEquals("OFFLINE_TRANSFER", sd.path("paymentMethod").asText());
        assertEquals("PENDING", sd.path("payments").get(0).path("status").asText());
        for (JsonNode s : sd.path("subOrders")) assertEquals("PAYMENT_REVIEW", s.path("status").asText());
        assertStock(p[2], 4, 1, 0);
        long paymentId = sd.path("payments").get(0).path("id").asLong();

        // 审核期间不可重复提交、不可取消、不可模拟支付
        mockMvc.perform(post("/api/orders/" + orderId + "/pay/offline").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(sub)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/orders/" + orderId + "/cancel").session(buyer)).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/orders/" + orderId + "/pay/mock").session(buyer)).andExpect(status().isBadRequest());

        // 平台财务待审核列表可见
        MvcResult listRes = mockMvc.perform(get("/api/admin/payments/offline?status=PENDING&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        boolean found = false;
        for (JsonNode row : json(listRes).path("data").path("list")) {
            if (row.path("id").asLong() == paymentId) {
                found = true;
                assertEquals("PAYMENT_REVIEW", row.path("orderStatus").asText());
                assertEquals("TXN-OFF-001", row.path("channelTxnNo").asText());
            }
        }
        assertTrue(found, "待审核列表应包含刚提交的线下转账单");

        // 平台驳回 → 回待支付、支付单 FAILED、库存仍预占
        mockMvc.perform(post("/api/admin/payments/offline/" + paymentId + "/reject").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"未查询到到账记录\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_PAYMENT"))
                .andExpect(jsonPath("$.data.cancelReason").doesNotExist());
        assertEquals("FAILED", jdbcTemplate.queryForObject(
                "SELECT status FROM payment_record WHERE id = ?", String.class, paymentId));
        assertStock(p[2], 4, 1, 0);

        // 重新提交
        Map<String, Object> sub2 = new LinkedHashMap<>();
        sub2.put("payerName", "孙七");
        sub2.put("transferNo", "TXN-OFF-002");
        sub2.put("amount", new BigDecimal("34.90"));
        MvcResult resub = mockMvc.perform(post("/api/orders/" + orderId + "/pay/offline").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(sub2)))
                .andExpect(status().isOk()).andReturn();
        long paymentId2 = json(resub).path("data").path("payments").get(0).path("id").asLong();
        assertEquals("PAYMENT_REVIEW", json(resub).path("data").path("status").asText());

        // 平台确认到账 → 订单 PAID、库存转已售、子订单 PAID
        MvcResult approved = mockMvc.perform(post("/api/admin/payments/offline/" + paymentId2 + "/approve").session(admin))
                .andExpect(status().isOk()).andReturn();
        JsonNode ad = json(approved).path("data");
        assertEquals("PAID", ad.path("status").asText());
        assertEquals("OFFLINE_TRANSFER", ad.path("paymentMethod").asText());
        assertEquals("SUCCESS", ad.path("payments").get(0).path("status").asText());
        for (JsonNode s : ad.path("subOrders")) assertEquals("PAID", s.path("status").asText());
        assertStock(p[2], 4, 0, 1);

        // 重复审核被拒绝
        mockMvc.perform(post("/api/admin/payments/offline/" + paymentId2 + "/approve").session(admin))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/payments/offline/" + paymentId2 + "/reject").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"重复操作\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void stockLimitAndTimeoutAutoCancel() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tpl = createFreightTemplate(owner, shopId);
        long[] p = publishPhysicalProduct(owner, admin, shopId, tpl, uniq("阶段四超时实体"));

        MockHttpSession buyer = registerAndLogin(uniq("p4timeout"));
        MockHttpSession buyer2 = registerAndLogin(uniq("p4stock"));
        long addrId = createAddress(buyer, "周八", true);
        addCart(buyer, p[1], 10); // 买空红规格全部库存
        JsonNode order = createOrder(buyer, addrId, null);
        long orderId = order.path("id").asLong();
        assertStock(p[1], 0, 10, 0);

        // 另一个买家无法加购/结算已占满的商品
        mockMvc.perform(post("/api/cart/items").session(buyer2).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + p[1] + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest());

        // 未到期不能被超时任务关闭
        assertFalse(orderService.cancelExpiredOrder(orderId));
        // 把支付截止改到过去，模拟超时
        jdbcTemplate.update("UPDATE order_main SET pay_timeout_at = DATE_SUB(NOW(), INTERVAL 1 MINUTE) WHERE id = ?", orderId);
        sqlSessionTemplate.clearCache();
        assertTrue(orderService.cancelExpiredOrder(orderId));
        mockMvc.perform(get("/api/orders/" + orderId).session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("超时未支付，系统自动取消"));
        assertStock(p[1], 10, 0, 0);
        // 释放后其他买家可重新加购
        addCart(buyer2, p[1], 1);
    }
}