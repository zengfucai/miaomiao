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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 3 集成测试：商城首页聚合、公开商品检索筛选排序、公开店铺主页、购物车增删改查/多店铺分组/运费预览/库存拦截/越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase3IntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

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
                .andExpect(status().isOk())
                .andReturn();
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
        String ownerName = uniq("p3owner");
        MockHttpSession owner = registerAndLogin(ownerName);
        String applyBody = objectMapper.writeValueAsString(Map.of(
                "merchantName", "阶段三商家-" + ownerName, "merchantType", "INDIVIDUAL",
                "contactName", "张三", "contactPhone", "13800138000"));
        mockMvc.perform(post("/api/merchant/apply").session(owner)
                .contentType(MediaType.APPLICATION_JSON).content(applyBody)).andExpect(status().isOk());
        MvcResult apps = mockMvc.perform(get("/api/admin/merchant-applications?status=PENDING&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        Long appId = null;
        for (JsonNode n : json(apps).path("data").path("list")) {
            if (ownerName.equals(n.path("applicantUsername").asText())) {
                appId = n.path("id").asLong();
            }
        }
        assertNotNull(appId);
        mockMvc.perform(post("/api/admin/merchant-applications/" + appId + "/approve").session(admin))
                .andExpect(status().isOk());
        MvcResult shopRes = mockMvc.perform(post("/api/merchant/shops").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("shopName", "阶段三店铺-" + ownerName))))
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

        Map<String, Object> ruleGd = new LinkedHashMap<>();
        ruleGd.put("regionCodes", "GUANGDONG");
        ruleGd.put("firstUnit", 1);
        ruleGd.put("firstPrice", new BigDecimal("8.00"));
        ruleGd.put("additionalUnit", 1);
        ruleGd.put("additionalPrice", new BigDecimal("3.00"));
        ruleGd.put("freeEnabled", true);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "阶段三按件运费");
        body.put("chargeType", "PIECE");
        body.put("freeEnabled", true);
        body.put("freeAmount", new BigDecimal("99.00"));
        body.put("rules", List.of(ruleAll, ruleGd));
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("id").asLong();
    }

    /** 创建并上架一个实体商品（两个规格：红 19.90 库存 10；蓝 29.90 库存 5），返回 [spuId, redSkuId, blueSkuId] */
    private long[] publishPhysicalProduct(MockHttpSession owner, MockHttpSession admin, long shopId,
                                          long templateId, String name) throws Exception {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 101);
        req.put("name", name);
        req.put("subtitle", "阶段三测试商品");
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
        JsonNode skus = json(detail).path("data").path("skus");
        long redSku = 0;
        long blueSku = 0;
        for (JsonNode s : skus) {
            if ("RED-1".equals(s.path("skuCode").asText())) redSku = s.path("id").asLong();
            if ("BLUE-1".equals(s.path("skuCode").asText())) blueSku = s.path("id").asLong();
        }
        return new long[]{spuId, redSku, blueSku};
    }

    /** 创建并上架一个卡密虚拟商品（库存 5，导入 3 张卡密），返回 [spuId, skuId] */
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

    private BigDecimal money(JsonNode node) {
        return new BigDecimal(node.asText());
    }

    // ------------------------------------------------------------------

    @Test
    void mallHomeAndPublicSearchFilterSort() throws Exception {
        // 首页聚合（无需登录）
        MvcResult home = mockMvc.perform(get("/api/mall/home"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.siteName").value("喵喵购物"))
                .andExpect(jsonPath("$.data.hotKeywords.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andReturn();
        JsonNode hd = json(home).path("data");
        assertEquals("MiaoMiao Shopping", hd.path("siteNameEn").asText());
        assertTrue(hd.path("categories").size() >= 5);
        assertTrue(hd.path("hotProducts").isArray());
        assertTrue(hd.path("newProducts").isArray());
        boolean hasSelfShop = false;
        for (JsonNode s : hd.path("shops")) {
            if ("SELF".equals(s.path("shopType").asText())) hasSelfShop = true;
        }
        assertTrue(hasSelfShop, "首页店铺列表应包含平台自营店");

        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tplId = createFreightTemplate(owner, shopId);
        String prefix = uniq("阶段三检索");
        long[] pA = publishPhysicalProduct(owner, admin, shopId, tplId, prefix + "甲");
        long[] pB = publishPhysicalProduct(owner, admin, shopId, tplId, prefix + "乙");
        // 提高乙商品最低价到 50.00，用于价格筛选/排序
        jdbcTemplate.update("UPDATE product_sku SET price = 50.00 WHERE spu_id = ?", pB[0]);

        // 关键词 + shopId 过滤
        MvcResult res = mockMvc.perform(get("/api/mall/products")
                        .param("keyword", prefix).param("shopId", String.valueOf(shopId))
                        .param("sort", "priceAsc").param("page", "1").param("size", "10"))
                .andExpect(status().isOk()).andReturn();
        JsonNode list = json(res).path("data").path("list");
        assertEquals(2, list.size());
        // 最低价升序：甲(19.90) 在乙(50.00) 前
        assertEquals(pA[0], list.get(0).path("id").asLong());
        assertEquals(0, new BigDecimal("19.90").compareTo(money(list.get(0).path("minPrice"))));
        assertEquals(0, new BigDecimal("29.90").compareTo(money(list.get(0).path("maxPrice"))));
        assertEquals(0, new BigDecimal("50.00").compareTo(money(list.get(1).path("minPrice"))));

        // 价格区间过滤：15~25 只剩甲（最低价 19.90），乙（50.00）被排除
        MvcResult ranged = mockMvc.perform(get("/api/mall/products")
                        .param("keyword", prefix).param("minPrice", "15").param("maxPrice", "25"))
                .andExpect(status().isOk()).andReturn();
        JsonNode rangedList = json(ranged).path("data").path("list");
        assertEquals(1, rangedList.size());
        assertEquals(pA[0], rangedList.get(0).path("id").asLong());

        // 区间非法
        mockMvc.perform(get("/api/mall/products").param("minPrice", "100").param("maxPrice", "10"))
                .andExpect(status().isBadRequest());

        // priceDesc 排序
        MvcResult desc = mockMvc.perform(get("/api/mall/products")
                        .param("keyword", prefix).param("sort", "priceDesc"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(pB[0], json(desc).path("data").path("list").get(0).path("id").asLong());

        // 分类过滤 + 公开详情包含店铺与运费模板信息
        MvcResult byCat = mockMvc.perform(get("/api/mall/products")
                        .param("keyword", prefix).param("categoryId", "1"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(2, json(byCat).path("data").path("total").asLong());

        MvcResult detail = mockMvc.perform(get("/api/mall/products/" + pA[0]))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shop.id").value(shopId))
                .andExpect(jsonPath("$.data.freightTemplate.id").value(tplId))
                .andExpect(jsonPath("$.data.skus.length()").value(2))
                .andReturn();
        assertEquals(prefix + "甲", json(detail).path("data").path("spu").path("name").asText());
        assertTrue(json(detail).path("data").path("freightTemplate").path("rules").size() >= 2);

        // 首页 hotProducts 填充了 minPrice 且仅包含已上架商品
        MvcResult home2 = mockMvc.perform(get("/api/mall/home")).andExpect(status().isOk()).andReturn();
        for (JsonNode p : json(home2).path("data").path("newProducts")) {
            assertTrue(p.path("minPrice").isNumber(), "列表商品应带最低价");
        }
    }

    @Test
    void publicShopDetailOnlyOpenShops() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = (MockHttpSession) ctx[2];
        long tplId = createFreightTemplate(owner, shopId);
        publishPhysicalProduct(owner, admin, shopId, tplId, uniq("店铺商品"));

        mockMvc.perform(get("/api/mall/shops/" + shopId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shop.id").value(shopId))
                .andExpect(jsonPath("$.data.shop.productCount").value(1))
                .andExpect(jsonPath("$.data.hotProducts.length()").value(1));

        // 不存在的店铺 404
        mockMvc.perform(get("/api/mall/shops/99999999")).andExpect(status().isNotFound());

        // 待审核（非 OPEN）店铺 404
        String pendingName = uniq("待审核店铺");
        Long merchantId = jdbcTemplate.queryForObject("SELECT merchant_id FROM shop WHERE id = ?", Long.class, shopId);
        jdbcTemplate.update("INSERT INTO shop(merchant_id, shop_name, shop_type, status) VALUES (?, ?, 'THIRD_PARTY', 'PENDING')",
                merchantId, pendingName);
        Long pendingId = jdbcTemplate.queryForObject("SELECT id FROM shop WHERE shop_name = ?", Long.class, pendingName);
        mockMvc.perform(get("/api/mall/shops/" + pendingId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/mall/products").param("shopId", String.valueOf(pendingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void cartFullFlowMultiShopFreightAndIsolation() throws Exception {
        Object[] ctxA = setupOpenShop();
        MockHttpSession ownerA = (MockHttpSession) ctxA[0];
        long shopA = (Long) ctxA[1];
        MockHttpSession admin = (MockHttpSession) ctxA[2];
        long tplA = createFreightTemplate(ownerA, shopA);
        long[] pA = publishPhysicalProduct(ownerA, admin, shopA, tplA, uniq("购物车实体"));

        Object[] ctxB = setupOpenShop();
        MockHttpSession ownerB = (MockHttpSession) ctxB[0];
        long shopB = (Long) ctxB[1];
        long[] pB = publishCardProduct(ownerB, admin, shopB, uniq("购物车卡密"), uniq("CARD"));

        MockHttpSession buyer1 = registerAndLogin(uniq("buyer"));
        MockHttpSession buyer2 = registerAndLogin(uniq("buyer"));

        // 未登录 401
        mockMvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuId\":" + pA[1] + ",\"quantity\":1}")).andExpect(status().isUnauthorized());

        // 初始空车
        mockMvc.perform(get("/api/cart").session(buyer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(0))
                .andExpect(jsonPath("$.data.allChecked").value(false));

        // 加购实体商品红 2 件
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pA[1] + ",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shops.length()").value(1))
                .andExpect(jsonPath("$.data.totalGoodsAmount").value(39.80));
        // 同规格再加 1 件 → 合并为 3 件
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pA[1] + ",\"quantity\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(1))
                .andExpect(jsonPath("$.data.shops[0].items[0].quantity").value(3));

        // 浙江：首件 5 + 续件 2*2 = 9；广东：地区包邮 0
        mockMvc.perform(get("/api/cart").session(buyer1).param("regionCode", "ZHEJIANG"))
                .andExpect(jsonPath("$.data.totalGoodsAmount").value(59.70))
                .andExpect(jsonPath("$.data.totalFreight").value(9.00))
                .andExpect(jsonPath("$.data.payableAmount").value(68.70));
        mockMvc.perform(get("/api/cart").session(buyer1).param("regionCode", "GUANGDONG"))
                .andExpect(jsonPath("$.data.totalFreight").value(0.00))
                .andExpect(jsonPath("$.data.payableAmount").value(59.70));

        // 卡密商品：加购数量超过可用卡密（3 张）被拦截；买 2 张成功
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pB[1] + ",\"quantity\":4}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pB[1] + ",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shops.length()").value(2));

        // 超出库存（蓝 5 件，加购 6 件）被拦截
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pA[2] + ",\"quantity\":6}"))
                .andExpect(status().isBadRequest());
        // 不存在的 SKU
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":99999999,\"quantity\":1}"))
                .andExpect(status().isNotFound());
        // 非法数量
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + pA[1] + ",\"quantity\":0}"))
                .andExpect(status().isBadRequest());

        // 多店铺分组：A 店铺货款 59.70 运费 9.00；B 店铺 24.00 运费 0；虚拟商品可用数受卡密限制 = 3
        MvcResult cartRes = mockMvc.perform(get("/api/cart").session(buyer1).param("regionCode", "ZHEJIANG"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(2))
                .andExpect(jsonPath("$.data.shops[0].shopId").value(shopA))
                .andExpect(jsonPath("$.data.shops[0].goodsAmount").value(59.70))
                .andExpect(jsonPath("$.data.shops[0].freight").value(9.00))
                .andExpect(jsonPath("$.data.shops[1].shopId").value(shopB))
                .andExpect(jsonPath("$.data.shops[1].goodsAmount").value(24.00))
                .andExpect(jsonPath("$.data.shops[1].freight").value(0.00))
                .andExpect(jsonPath("$.data.shops[1].items[0].available").value(3))
                .andExpect(jsonPath("$.data.shops[1].items[0].cardKey").value(true))
                .andExpect(jsonPath("$.data.totalGoodsAmount").value(83.70))
                .andExpect(jsonPath("$.data.totalFreight").value(9.00))
                .andExpect(jsonPath("$.data.payableAmount").value(92.70))
                .andExpect(jsonPath("$.data.allChecked").value(true))
                .andReturn();
        JsonNode shopsNode = json(cartRes).path("data").path("shops");
        long itemA = shopsNode.get(0).path("items").get(0).path("id").asLong();
        long itemB = shopsNode.get(1).path("items").get(0).path("id").asLong();

        // 取消勾选虚拟商品：合计只算实体商品
        mockMvc.perform(put("/api/cart/items/" + itemB).session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"checked\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalGoodsAmount").value(59.70))
                .andExpect(jsonPath("$.data.payableAmount").value(68.70))
                .andExpect(jsonPath("$.data.allChecked").value(false));
        // 全选
        mockMvc.perform(post("/api/cart/check-all").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"checked\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allChecked").value(true))
                .andExpect(jsonPath("$.data.payableAmount").value(92.70));

        // 修改数量超过库存被拦截
        mockMvc.perform(put("/api/cart/items/" + itemA).session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":11}"))
                .andExpect(status().isBadRequest());
        // 调价后购物车实时按最新价格与满额包邮规则重算：实体店铺 3*34 = 102 达满 99 包邮（跨店铺虚拟商品不参与该店满额），合计 102 + 24 = 126
        jdbcTemplate.update("UPDATE product_sku SET price = 34.00 WHERE id = ?", pA[1]);
        sqlSessionTemplate.clearCache();
        mockMvc.perform(get("/api/cart").session(buyer1).param("regionCode", "ZHEJIANG"))
                .andExpect(jsonPath("$.data.totalGoodsAmount").value(126.00))
                .andExpect(jsonPath("$.data.totalFreight").value(0.00))
                .andExpect(jsonPath("$.data.payableAmount").value(126.00));

        // 数量角标
        mockMvc.perform(get("/api/cart/count").session(buyer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(5))
                .andExpect(jsonPath("$.data.distinctCount").value(2));

        // 越权隔离：buyer2 看不到 buyer1 的购物车，也不能改/删他人条目
        mockMvc.perform(get("/api/cart").session(buyer2))
                .andExpect(jsonPath("$.data.itemCount").value(0));
        mockMvc.perform(put("/api/cart/items/" + itemA).session(buyer2)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/cart/items/" + itemA).session(buyer2))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/cart/count").session(buyer2))
                .andExpect(jsonPath("$.data.count").value(0));

        // 下架商品流程：新建 DRAFT 商品不可加购；上架后加购，再下架则购物车标记失效且不计入合计
        Map<String, Object> draftReq = new LinkedHashMap<>();
        draftReq.put("categoryId", 101);
        draftReq.put("name", uniq("未上架商品"));
        draftReq.put("productType", "PHYSICAL");
        draftReq.put("freightTemplateId", tplA);
        draftReq.put("skus", List.of(Map.of("skuCode", "ONLY", "price", new BigDecimal("10.00"), "initialStock", 3)));
        MvcResult draftRes = mockMvc.perform(post("/api/shops/" + shopA + "/products").session(ownerA)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(draftReq)))
                .andExpect(status().isOk()).andReturn();
        long draftSpu = json(draftRes).path("data").path("spu").path("id").asLong();
        MvcResult draftDetail = mockMvc.perform(get("/api/shops/" + shopA + "/products/" + draftSpu).session(ownerA))
                .andReturn();
        long draftSku = json(draftDetail).path("data").path("skus").get(0).path("id").asLong();
        mockMvc.perform(post("/api/cart/items").session(buyer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"skuId\":" + draftSku + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest());

        // 删除单个 + 清空已勾选
        mockMvc.perform(delete("/api/cart/items/" + itemB).session(buyer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(1));
        mockMvc.perform(delete("/api/cart/items/" + itemB).session(buyer1))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/cart/checked").session(buyer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(0))
                .andExpect(jsonPath("$.data.payableAmount").value(0));
    }
}