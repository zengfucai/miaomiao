package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.fulfillment.service.FulfillmentService;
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
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 5 集成测试：多包裹发货、物流轨迹、买家确认收货、自动确认收货、
 * 虚拟商品交付记录、仅退款/退货退款/换货、商家驳回、平台介入、库存回补、越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase5IntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    FulfillmentService fulfillmentService;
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
        String ownerName = uniq("p5owner");
        MockHttpSession owner = registerAndLogin(ownerName);
        mockMvc.perform(post("/api/merchant/apply").session(owner).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("merchantName", "阶段五商家-" + ownerName,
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
                        .content(objectMapper.writeValueAsString(Map.of("shopName", "阶段五店铺-" + ownerName))))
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
        body.put("name", "阶段五按件运费");
        body.put("chargeType", "PIECE");
        body.put("freeEnabled", false);
        body.put("rules", List.of(ruleAll));
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    /** 实体商品：红 19.90 库存 10；蓝 29.90 库存 5 → [spuId, redSkuId, blueSkuId] */
    private long[] publishPhysicalProduct(MockHttpSession owner, MockHttpSession admin, long shopId,
                                          long templateId, String name) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 101);
        req.put("name", name);
        req.put("subtitle", "阶段五测试商品");
        req.put("description", "描述");
        req.put("productType", "PHYSICAL");
        req.put("freightTemplateId", templateId);
        req.put("weightGrams", 500);
        req.put("specDefs", List.of(Map.of("name", "颜色", "values", List.of("红", "蓝"))));
        Map<String, Object> red = new LinkedHashMap<>();
        red.put("skuCode", "RED-1");
        red.put("spec", Map.of("颜色", "红"));
        red.put("price", new BigDecimal("19.90"));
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
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}")).andExpect(status().isOk());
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

    private long[] publishCardProduct(MockHttpSession owner, MockHttpSession admin, long shopId, String name) throws Exception {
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
                .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/skus/" + skuId + "/cards/import")
                        .session(owner).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cards", "P5-001\nP5-002\nP5-003"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk());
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

    /** 下单并模拟支付：items 为 [skuId, qty, skuId, qty, ...]，返回订单详情 data */
    private JsonNode createPaidOrder(MockHttpSession buyer, long addressId, Object... items) throws Exception {
        for (int i = 0; i < items.length; i += 2) {
            mockMvc.perform(post("/api/cart/items").session(buyer).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"skuId\":" + items[i] + ",\"quantity\":" + items[i + 1] + "}"))
                    .andExpect(status().isOk());
        }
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

    private JsonNode applyAfterSale(MockHttpSession buyer, long orderId, long itemId, String type, int qty, String reason) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderItemId", itemId);
        body.put("type", type);
        body.put("quantity", qty);
        body.put("reason", reason);
        body.put("description", "阶段五测试描述");
        MvcResult res = mockMvc.perform(post("/api/orders/" + orderId + "/aftersales").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data");
    }

    private JsonNode subOf(JsonNode orderData, int index) {
        return orderData.path("subOrders").get(index);
    }

    // ==================================================================

    @Test
    void multiPackageShippingAndConfirmAndAutoConfirm() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tpl = createFreightTemplate(owner, shopId);
        long[] p = publishPhysicalProduct(owner, admin, shopId, tpl, "阶段五实体-" + uniq("p"));
        long redSku = p[1], blueSku = p[2];

        MockHttpSession buyer = registerAndLogin(uniq("p5buyer"));
        MockHttpSession other = registerAndLogin(uniq("p5other"));
        long addr = createAddress(buyer);

        // 订单1：红 2 + 蓝 1
        JsonNode order = createPaidOrder(buyer, addr, redSku, 2, blueSku, 1);
        long orderId = order.path("id").asLong();
        assertEquals("PAID", order.path("status").asText());
        JsonNode sub = subOf(order, 0);
        long subId = sub.path("id").asLong();
        long redItemId = sub.path("items").get(0).path("id").asLong();
        long blueItemId = sub.path("items").get(1).path("id").asLong();
        assertEquals("待发货", sub.path("statusText").asText());
        assertEquals(2, sub.path("items").get(0).path("quantity").asInt());
        assertTrue(buyer.getAttribute("userId") != null);

        // 商家子订单列表
        MvcResult listRes = mockMvc.perform(get("/api/shops/" + shopId + "/sub-orders?status=PAID").session(owner))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, json(listRes).path("data").path("total").asInt());
        // 越权：买家访问商家接口 403，其他商家无权限也 403
        mockMvc.perform(get("/api/shops/" + shopId + "/sub-orders").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(buyer)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());

        // 参数校验：缺物流公司、超出可发数量
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"carrier\":\"\",\"trackingNo\":\"SF123456\"}"))
                .andExpect(status().isBadRequest());
        // 第一个包裹发出 1 件红：子订单仍待发货（未发完）
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF10000001\",\"remark\":\"先发一半\",\"items\":[{\"orderItemId\":" + redItemId + ",\"quantity\":1}]}"))
                .andExpect(status().isOk());
        // 剩余可发红仅 1 件，再发 2 件应拦截
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF10000002\",\"items\":[{\"orderItemId\":" + redItemId + ",\"quantity\":2}]}"))
                .andExpect(status().isBadRequest());

        // 重新读取：剩余可发红=1、蓝=1
        MvcResult shopSub = mockMvc.perform(get("/api/shops/" + shopId + "/sub-orders/" + subId).session(owner))
                .andExpect(status().isOk()).andReturn();
        JsonNode subData = json(shopSub).path("data");
        assertEquals("PAID", subData.path("status").asText());
        assertEquals(1, subData.path("deliveries").size());
        assertEquals(1, subData.path("items").get(0).path("shippedQuantity").asInt());
        assertEquals(1, subData.path("items").get(0).path("remainingShippable").asInt());
        assertEquals(1, subData.path("items").get(1).path("remainingShippable").asInt());

        // 第二包裹发剩余红 1 + 蓝 1 → 子订单 SHIPPED、总订单 SHIPPED
        MvcResult ship2 = mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"中通快递\",\"trackingNo\":\"ZT20000002\",\"items\":[{\"orderItemId\":" + redItemId + ",\"quantity\":1},{\"orderItemId\":" + blueItemId + ",\"quantity\":1}]}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode ship2Data = json(ship2).path("data");
        assertEquals("SHIPPED", ship2Data.path("status").asText());
        assertEquals("已发货", ship2Data.path("statusText").asText());
        assertEquals(2, ship2Data.path("deliveries").size());
        assertEquals(1, ship2Data.path("deliveries").get(0).path("traces").size());
        assertFalse(ship2Data.path("canShip").asBoolean());
        JsonNode buyerDetail = orderDetail(buyer, orderId);
        assertEquals("SHIPPED", buyerDetail.path("status").asText());
        assertEquals(2, buyerDetail.path("deliveries").size());
        assertEquals(2, buyerDetail.path("deliveries").get(1).path("items").size());
        assertEquals("顺丰速运", buyerDetail.path("deliveries").get(0).path("carrier").asText());

        // 再多发拦截
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF99999999\",\"items\":[{\"orderItemId\":" + redItemId + ",\"quantity\":1}]}"))
                .andExpect(status().isBadRequest());

        // 越权确认收货 404；买家确认收货 → 子单/总单 COMPLETED，包裹 DELIVERED + 轨迹+1
        mockMvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").session(other)).andExpect(status().isNotFound());
        MvcResult confirm = mockMvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").session(buyer))
                .andExpect(status().isOk()).andReturn();
        JsonNode confirmed = json(confirm).path("data");
        assertEquals("COMPLETED", confirmed.path("status").asText());
        assertEquals("COMPLETED", confirmed.path("subOrders").get(0).path("status").asText());
        for (JsonNode d : confirmed.path("deliveries")) {
            assertEquals("DELIVERED", d.path("status").asText());
            assertTrue(d.path("traces").size() >= 2);
            assertTrue(d.path("traces").get(d.path("traces").size() - 1).path("description").asText().contains("确认收货"));
        }
        mockMvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").session(buyer)).andExpect(status().isBadRequest());
        // 完成后不能发货
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF99999998\",\"items\":[{\"orderItemId\":" + blueItemId + ",\"quantity\":1}]}"))
                .andExpect(status().isBadRequest());

        // 订单2：自动确认收货（发货后把 shipped_at 改到 10 天前）
        JsonNode order2 = createPaidOrder(buyer, addr, blueSku, 1);
        long order2Id = order2.path("id").asLong();
        long sub2Id = subOf(order2, 0).path("id").asLong();
        long blueItem2 = subOf(order2, 0).path("items").get(0).path("id").asLong();
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + sub2Id + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"圆通速递\",\"trackingNo\":\"YT30000003\",\"items\":[{\"orderItemId\":" + blueItem2 + ",\"quantity\":1}]}"))
                .andExpect(status().isOk());
        jdbcTemplate.update("UPDATE order_sub SET shipped_at = DATE_SUB(NOW(), INTERVAL 10 DAY) WHERE id = ?", sub2Id);
        sqlSessionTemplate.clearCache();
        assertTrue(fulfillmentService.autoConfirmDue() >= 1);
        JsonNode detail2 = orderDetail(buyer, order2Id);
        assertEquals("COMPLETED", detail2.path("subOrders").get(0).path("status").asText());
        assertEquals("COMPLETED", detail2.path("status").asText());
        boolean hasSystemLog = false;
        for (JsonNode l : detail2.path("statusLogs")) {
            if ("SYSTEM".equals(l.path("operatorType").asText()) && "COMPLETED".equals(l.path("toStatus").asText())
                    && l.path("remark").asText().contains("自动确认")) hasSystemLog = true;
        }
        assertTrue(hasSystemLog);
    }

    @Test
    void virtualDeliveryAndCardAfterSaleBlocked() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long[] card = publishCardProduct(owner, admin, shopId, "阶段五卡密-" + uniq("c"));
        long cardSku = card[1];

        MockHttpSession buyer = registerAndLogin(uniq("p5card"));
        long addr = createAddress(buyer);
        JsonNode order = createPaidOrder(buyer, addr, cardSku, 1);
        long orderId = order.path("id").asLong();
        JsonNode sub = subOf(order, 0);
        long subId = sub.path("id").asLong();
        JsonNode item = sub.path("items").get(0);
        // 卡密发放 + 虚拟交付记录
        assertEquals(1, item.path("cards").size());
        assertEquals("CARD_KEY", item.path("virtualDelivery").path("deliveryType").asText());
        assertEquals("DELIVERED", item.path("virtualDelivery").path("status").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_virtual_delivery WHERE order_id = ?", Integer.class, orderId));
        // 虚拟商品不能物流发货
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF77777777\",\"items\":[{\"orderItemId\":" + item.path("id").asLong() + ",\"quantity\":1}]}"))
                .andExpect(status().isBadRequest());
        // 卡密商品不支持售后
        mockMvc.perform(post("/api/orders/" + orderId + "/aftersales").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderItemId\":" + item.path("id").asLong() + ",\"type\":\"REFUND_ONLY\",\"reason\":\"不想要了\"}"))
                .andExpect(status().isBadRequest());
        assertFalse(item.path("canApplyAftersale").asBoolean());
        // 无实物可确认收货
        mockMvc.perform(post("/api/orders/" + orderId + "/confirm-receipt").session(buyer)).andExpect(status().isBadRequest());
    }

    @Test
    void refundOnlyRejectPlatformAndFullRefund() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tpl = createFreightTemplate(owner, shopId);
        long[] p = publishPhysicalProduct(owner, admin, shopId, tpl, "阶段五退款-" + uniq("r"));
        long redSku = p[1];

        MockHttpSession buyer = registerAndLogin(uniq("p5refund"));
        MockHttpSession other = registerAndLogin(uniq("p5rother"));
        long addr = createAddress(buyer);
        JsonNode order = createPaidOrder(buyer, addr, redSku, 2);
        long orderId = order.path("id").asLong();
        long itemId = subOf(order, 0).path("items").get(0).path("id").asLong();
        assertStock(redSku, 8, 0, 2);

        // 申请退货退款 1 件
        JsonNode as = applyAfterSale(buyer, orderId, itemId, "RETURN_REFUND", 1, "尺码不合适");
        long asId = as.path("id").asLong();
        assertEquals("PENDING", as.path("status").asText());
        assertEquals("待商家处理", as.path("statusText").asText());
        assertEquals(0, new BigDecimal("19.90").compareTo(as.path("refundAmount").decimalValue()));
        assertTrue(as.path("afterSaleNo").asText().startsWith("AS"));
        // 同商品重复申请拦截；数量超限拦截
        mockMvc.perform(post("/api/orders/" + orderId + "/aftersales").session(buyer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderItemId\":" + itemId + ",\"type\":\"REFUND_ONLY\",\"reason\":\"重复申请\"}"))
                .andExpect(status().isBadRequest());
        // 越权查看 404；普通买家访问商家/平台接口 403
        mockMvc.perform(get("/api/aftersales/" + asId).session(other)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/shops/" + shopId + "/aftersales").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/aftersales").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/aftersales/" + asId + "/return-shipment").session(buyer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"returnCarrier\":\"顺丰\",\"returnTrackingNo\":\"SF123\"}"))
                .andExpect(status().isBadRequest()); // 状态不是待退货

        // 商家列表能看到；缺驳回原因 400；商家驳回
        MvcResult shopList = mockMvc.perform(get("/api/shops/" + shopId + "/aftersales?status=PENDING&size=50").session(owner))
                .andExpect(status().isOk()).andReturn();
        boolean found = false;
        for (JsonNode n : json(shopList).path("data").path("list")) if (n.path("id").asLong() == asId) found = true;
        assertTrue(found);
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + asId + "/reject").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}"))
                .andExpect(status().isBadRequest());
        MvcResult rejected = mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + asId + "/reject").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"商品已使用影响二次销售\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("REJECTED", json(rejected).path("data").path("status").asText());
        assertEquals("商品已使用影响二次销售", json(rejected).path("data").path("rejectReason").asText());
        // 驳回后不可商家伙商家重复处理
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + asId + "/approve").session(owner))
                .andExpect(status().isBadRequest());

        // 买家申请平台介入 → PLATFORM
        MvcResult plat = mockMvc.perform(post("/api/aftersales/" + asId + "/platform-intervene").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"商品存在质量问题，申请平台核实\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("PLATFORM", json(plat).path("data").path("status").asText());
        // 越权平台处理 403；平台列表包含；无说明 400
        mockMvc.perform(post("/api/admin/aftersales/" + asId + "/resolve").session(buyer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"APPROVE\",\"remark\":\"测试说明\"}"))
                .andExpect(status().isForbidden());
        MvcResult adminList = mockMvc.perform(get("/api/admin/aftersales?status=PLATFORM&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        boolean adminFound = false;
        for (JsonNode n : json(adminList).path("data").path("list")) if (n.path("id").asLong() == asId) adminFound = true;
        assertTrue(adminFound);
        mockMvc.perform(post("/api/admin/aftersales/" + asId + "/resolve").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"APPROVE\",\"remark\":\"\"}"))
                .andExpect(status().isBadRequest());
        // 平台支持买家：退款 1 件 → REFUNDED，退款记录、明细/子单/总单退款汇总、库存回补（未发货仅退款/退货直接回补）
        MvcResult resolved = mockMvc.perform(post("/api/admin/aftersales/" + asId + "/resolve").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"APPROVE\",\"remark\":\"核实属实，支持退款\"}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode resolvedData = json(resolved).path("data");
        assertEquals("REFUNDED", resolvedData.path("status").asText());
        assertEquals("APPROVE", resolvedData.path("platformResult").asText());
        assertEquals(1, resolvedData.path("refunds").size());
        assertEquals(0, new BigDecimal("19.90").compareTo(resolvedData.path("refunds").get(0).path("amount").decimalValue()));
        assertTrue(resolvedData.path("logs").size() >= 4);
        // 再次裁定被拒
        mockMvc.perform(post("/api/admin/aftersales/" + asId + "/resolve").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"APPROVE\",\"remark\":\"重复处理\"}"))
                .andExpect(status().isBadRequest());

        Map<String, Object> itemRow = jdbcTemplate.queryForMap(
                "SELECT refunded_quantity, refunded_amount, shipped_quantity FROM order_item WHERE id = ?", itemId);
        assertEquals(1, ((Number) itemRow.get("refunded_quantity")).intValue());
        assertEquals(0, new BigDecimal("19.90").compareTo((BigDecimal) itemRow.get("refunded_amount")));
        Map<String, Object> subRow = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM order_sub WHERE id = (SELECT sub_order_id FROM order_item WHERE id = ?)", itemId);
        assertEquals("PAID", subRow.get("status"));
        assertEquals(0, new BigDecimal("19.90").compareTo((BigDecimal) subRow.get("refunded_amount")));
        Map<String, Object> mainRow = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM order_main WHERE id = ?", orderId);
        assertEquals("PAID", mainRow.get("status"));
        assertEquals(0, new BigDecimal("19.90").compareTo((BigDecimal) mainRow.get("refunded_amount")));
        assertStock(redSku, 9, 0, 1);

        // 剩余 1 件申请仅退款，商家同意 → 子单/总单全部 REFUNDED，库存恢复
        JsonNode as2 = applyAfterSale(buyer, orderId, itemId, "REFUND_ONLY", 1, "剩余一件也退");
        long as2Id = as2.path("id").asLong();
        MvcResult approved = mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as2Id + "/approve").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"remark\":\"同意\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("REFUNDED", json(approved).path("data").path("status").asText());
        JsonNode finalOrder = orderDetail(buyer, orderId);
        assertEquals("REFUNDED", finalOrder.path("status").asText());
        assertEquals("REFUNDED", finalOrder.path("subOrders").get(0).path("status").asText());
        assertEquals(2, finalOrder.path("refunds").size());
        assertStock(redSku, 10, 0, 0);
        // 已退款订单不能再申请售后
        mockMvc.perform(post("/api/orders/" + orderId + "/aftersales").session(buyer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderItemId\":" + itemId + ",\"type\":\"REFUND_ONLY\",\"reason\":\"已退款再申请\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnRefundAndExchangeAndPlatformReject() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tpl = createFreightTemplate(owner, shopId);
        long[] p = publishPhysicalProduct(owner, admin, shopId, tpl, "阶段五换货-" + uniq("e"));
        long redSku = p[1], blueSku = p[2];

        MockHttpSession buyer = registerAndLogin(uniq("p5exchange"));
        long addr = createAddress(buyer);
        JsonNode order = createPaidOrder(buyer, addr, redSku, 1, blueSku, 1);
        long orderId = order.path("id").asLong();
        JsonNode sub = subOf(order, 0);
        long subId = sub.path("id").asLong();
        long redItemId = sub.path("items").get(0).path("id").asLong();
        long blueItemId = sub.path("items").get(1).path("id").asLong();

        // 发货全部：红+蓝
        mockMvc.perform(post("/api/shops/" + shopId + "/sub-orders/" + subId + "/deliveries").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrier\":\"顺丰速运\",\"trackingNo\":\"SF55550001\",\"items\":[{\"orderItemId\":" + redItemId + ",\"quantity\":1},{\"orderItemId\":" + blueItemId + ",\"quantity\":1}]}"))
                .andExpect(status().isOk());

        // 红：退货退款全流程
        JsonNode as1 = applyAfterSale(buyer, orderId, redItemId, "RETURN_REFUND", 1, "颜色不喜欢");
        long as1Id = as1.path("id").asLong();
        MvcResult appr1 = mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as1Id + "/approve").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"remark\":\"同意退货，请寄回\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("WAIT_RETURN", json(appr1).path("data").path("status").asText());
        // 其他买家不能代寄回 404；状态不对时商家确认收货 400
        MockHttpSession other = registerAndLogin(uniq("p5exother"));
        mockMvc.perform(post("/api/aftersales/" + as1Id + "/return-shipment").session(other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"returnCarrier\":\"顺丰\",\"returnTrackingNo\":\"SF0001\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as1Id + "/confirm-return").session(owner))
                .andExpect(status().isBadRequest());
        // 买家寄回
        mockMvc.perform(post("/api/aftersales/" + as1Id + "/return-shipment").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"returnCarrier\":\"顺丰速运\",\"returnTrackingNo\":\"SF-RET-001\"}"))
                .andExpect(status().isOk());
        // 商家确认收到退货 → REFUNDED（退货回补库存），子单因蓝色未退仍为 SHIPPED
        MvcResult conf1 = mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as1Id + "/confirm-return").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"remark\":\"已收到退货\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("REFUNDED", json(conf1).path("data").path("status").asText());
        JsonNode detailAfterRefund = orderDetail(buyer, orderId);
        assertEquals("SHIPPED", detailAfterRefund.path("status").asText());
        assertEquals("SHIPPED", detailAfterRefund.path("subOrders").get(0).path("status").asText());
        assertEquals(0, new BigDecimal("19.90").compareTo(detailAfterRefund.path("refundedAmount").decimalValue()));
        assertStock(redSku, 10, 0, 0);  // 红已退回入库
        assertStock(blueSku, 4, 0, 1);

        // 蓝：换货全流程
        JsonNode as2 = applyAfterSale(buyer, orderId, blueItemId, "EXCHANGE", 1, "换一个颜色");
        long as2Id = as2.path("id").asLong();
        assertEquals(0, BigDecimal.ZERO.compareTo(as2.path("refundAmount").decimalValue()));
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as2Id + "/approve").session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/aftersales/" + as2Id + "/return-shipment").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"returnCarrier\":\"中通快递\",\"returnTrackingNo\":\"ZT-RET-002\"}"))
                .andExpect(status().isOk());
        // 缺换货物流单号 400
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as2Id + "/confirm-return").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"exchangeCarrier\":\"中通快递\"}"))
                .andExpect(status().isBadRequest());
        MvcResult conf2 = mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as2Id + "/confirm-return").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exchangeCarrier\":\"中通快递\",\"exchangeTrackingNo\":\"ZT-EX-008\",\"remark\":\"已换新寄出\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("EXCHANGED", json(conf2).path("data").path("status").asText());
        assertEquals("ZT-EX-008", json(conf2).path("data").path("exchangeTrackingNo").asText());
        // 换货无退款金额变化
        assertEquals(0, new BigDecimal("19.90").compareTo(orderDetail(buyer, orderId).path("refundedAmount").decimalValue()));

        // 另一单：商家驳回 → 平台介入 → 平台驳回买家 → CLOSED，可再次申请（因不再 active）
        JsonNode order2 = createPaidOrder(buyer, addr, redSku, 1);
        long order2Id = order2.path("id").asLong();
        long item2 = subOf(order2, 0).path("items").get(0).path("id").asLong();
        JsonNode as3 = applyAfterSale(buyer, order2Id, item2, "REFUND_ONLY", 1, "不想要了");
        long as3Id = as3.path("id").asLong();
        mockMvc.perform(post("/api/shops/" + shopId + "/aftersales/" + as3Id + "/reject").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"已发货，需拒收后退回\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/aftersales/" + as3Id + "/platform-intervene").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"认为商家处理不合理\"}"))
                .andExpect(status().isOk());
        MvcResult rejectByPlatform = mockMvc.perform(post("/api/admin/aftersales/" + as3Id + "/resolve").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"REJECT\",\"remark\":\"商品已发出，建议收货后处理\"}"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("CLOSED", json(rejectByPlatform).path("data").path("status").asText());
        assertEquals("REJECT", json(rejectByPlatform).path("data").path("platformResult").asText());
        // 关闭后买家可撤销/重新申请：重新申请不因 active 拦截（会生成新售后单）
        JsonNode as4 = applyAfterSale(buyer, order2Id, item2, "REFUND_ONLY", 1, "再次尝试申请");
        assertNotEquals(as3Id, as4.path("id").asLong());
        // 买家撤销
        MvcResult cancelled = mockMvc.perform(post("/api/aftersales/" + as4.path("id").asLong() + "/cancel").session(buyer))
                .andExpect(status().isOk()).andReturn();
        assertEquals("CANCELLED", json(cancelled).path("data").path("status").asText());
        // 我的售后列表
        MvcResult myList = mockMvc.perform(get("/api/aftersales?page=1&size=20").session(buyer))
                .andExpect(status().isOk()).andReturn();
        assertTrue(json(myList).path("data").path("total").asInt() >= 4);
    }

    private void assertStock(long skuId, int available, int reserved, int sold) {
        Map<String, Object> inv = jdbcTemplate.queryForMap(
                "SELECT available, reserved, sold FROM sku_inventory WHERE sku_id = ?", skuId);
        assertEquals(available, ((Number) inv.get("available")).intValue(), "available");
        assertEquals(reserved, ((Number) inv.get("reserved")).intValue(), "reserved");
        assertEquals(sold, ((Number) inv.get("sold")).intValue(), "sold");
    }
}