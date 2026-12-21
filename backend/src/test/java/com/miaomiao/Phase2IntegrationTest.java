package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 2 集成测试：分类品牌、运费模板与计算、商品 SPU/SKU 生命周期与审核、虚拟卡密商品、库存调整流水。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase2IntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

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

    /** 创建一个已审核通过、状态为 OPEN 的第三方店铺，返回 [ownerSession, shopId] */
    private Object[] setupOpenShop() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String ownerName = uniq("owner");
        MockHttpSession owner = registerAndLogin(ownerName);
        String applyBody = objectMapper.writeValueAsString(Map.of(
                "merchantName", "测试商家-" + ownerName, "merchantType", "INDIVIDUAL",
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
                        .content(objectMapper.writeValueAsString(Map.of("shopName", "测试店铺-" + ownerName))))
                .andExpect(status().isOk()).andReturn();
        long shopId = json(shopRes).path("data").path("id").asLong();
        mockMvc.perform(post("/api/admin/shops/" + shopId + "/approve").session(admin))
                .andExpect(status().isOk());
        return new Object[]{owner, shopId};
    }

    private long createFreightTemplate(MockHttpSession session, long shopId) throws Exception {
        Map<String, Object> ruleAll = new LinkedHashMap<>();
        ruleAll.put("regionCodes", "ALL");
        ruleAll.put("firstUnit", 1);
        ruleAll.put("firstPrice", new BigDecimal("5.00"));
        ruleAll.put("additionalUnit", 1);
        ruleAll.put("additionalPrice", new BigDecimal("2.00"));
        ruleAll.put("freeEnabled", false);

        Map<String, Object> ruleGd = new LinkedHashMap<>();
        ruleGd.put("regionCodes", "GUANGDONG, GUANGXI");
        ruleGd.put("firstUnit", 1);
        ruleGd.put("firstPrice", new BigDecimal("8.00"));
        ruleGd.put("additionalUnit", 1);
        ruleGd.put("additionalPrice", new BigDecimal("3.00"));
        ruleGd.put("freeEnabled", true);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "按件运费");
        body.put("chargeType", "PIECE");
        body.put("freeEnabled", true);
        body.put("freeAmount", new BigDecimal("99.00"));
        body.put("rules", List.of(ruleAll, ruleGd));
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rules.length()").value(2))
                .andReturn();
        return json(res).path("data").path("id").asLong();
    }

    private Map<String, Object> physicalProductReq(long freightTemplateId) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 101);
        req.put("name", "测试手机");
        req.put("subtitle", "测试用商品");
        req.put("description", "描述");
        req.put("productType", "PHYSICAL");
        req.put("freightTemplateId", freightTemplateId);
        req.put("weightGrams", 500);
        req.put("specDefs", List.of(Map.of("name", "颜色", "values", List.of("红", "蓝"))));

        Map<String, Object> sku1 = new LinkedHashMap<>();
        sku1.put("skuCode", "RED-1");
        sku1.put("spec", Map.of("颜色", "红"));
        sku1.put("price", new BigDecimal("19.90"));
        sku1.put("initialStock", 10);
        Map<String, Object> sku2 = new LinkedHashMap<>();
        sku2.put("skuCode", "BLUE-1");
        sku2.put("spec", Map.of("颜色", "蓝"));
        sku2.put("price", new BigDecimal("29.90"));
        sku2.put("initialStock", 5);
        req.put("skus", List.of(sku1, sku2));
        return req;
    }

    private long createProduct(MockHttpSession session, long shopId, Map<String, Object> req) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/shops/" + shopId + "/products").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk()).andReturn();
        return json(res).path("data").path("spu").path("id").asLong();
    }

    private List<String> reserveCalc(long templateId, String region, int pieces, int weight, String amount) throws Exception {
        List<String> args = new ArrayList<>();
        args.add("templateId=" + templateId);
        args.add("regionCode=" + region);
        args.add("pieces=" + pieces);
        args.add("weightGrams=" + weight);
        args.add("goodsAmount=" + amount);
        return args;
    }

    private BigDecimal calc(long templateId, String region, int pieces, int weight, String goodsAmount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateId", templateId);
        body.put("regionCode", region);
        body.put("pieces", pieces);
        body.put("weightGrams", weight);
        body.put("goodsAmount", goodsAmount);
        MvcResult res = mockMvc.perform(post("/api/freight/calculate")
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn();
        return new BigDecimal(json(res).path("data").path("freight").asText());
    }

    // ------------------------------------------------------------------

    @Test
    void catalogPublicAndAdminOperations() throws Exception {
        // 公开分类树已包含种子数据
        MvcResult tree = mockMvc.perform(get("/api/catalog/categories/tree"))
                .andExpect(status().isOk()).andReturn();
        JsonNode roots = json(tree).path("data");
        assertTrue(roots.size() >= 5, "应至少包含 5 个种子顶级分类");

        // 普通买家不能管理分类/品牌
        MockHttpSession buyer = registerAndLogin(uniq("buyer"));
        mockMvc.perform(post("/api/admin/categories").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isForbidden());

        MockHttpSession admin = login("admin", "Admin@123456");
        String catName = uniq("分类");
        MvcResult catRes = mockMvc.perform(post("/api/admin/categories").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("parentId", 5, "name", catName))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value(2))
                .andReturn();
        long catId = json(catRes).path("data").path("id").asLong();
        // 同级重名被拒
        mockMvc.perform(post("/api/admin/categories").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("parentId", 5, "name", catName))))
                .andExpect(status().isBadRequest());
        // 停用后公开树不显示
        mockMvc.perform(put("/api/admin/categories/" + catId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", catName, "status", "DISABLED"))))
                .andExpect(status().isOk());

        String brandName = uniq("品牌");
        MvcResult brandRes = mockMvc.perform(post("/api/admin/brands").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", brandName, "description", "测试"))))
                .andExpect(status().isOk()).andReturn();
        long brandId = json(brandRes).path("data").path("id").asLong();
        mockMvc.perform(get("/api/catalog/brands"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.name=='" + brandName + "')]").exists());
        mockMvc.perform(put("/api/admin/brands/" + brandId).session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", brandName, "status", "DISABLED"))))
                .andExpect(status().isOk());
    }

    @Test
    void freightTemplateValidationAndCalculation() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];

        long tplId = createFreightTemplate(owner, shopId);
        // 默认地区，1 件 5 元
        assertEquals(0, new BigDecimal("5.00").compareTo(calc(tplId, "ZHEJIANG", 1, 100, "10")));
        // 3 件：5 + 2*2 = 9 元
        assertEquals(0, new BigDecimal("9.00").compareTo(calc(tplId, "ZHEJIANG", 3, 100, "10")));
        // 指定地区包邮
        assertEquals(0, BigDecimal.ZERO.compareTo(calc(tplId, "GUANGDONG", 3, 100, "10")));
        // 满 99 包邮
        assertEquals(0, BigDecimal.ZERO.compareTo(calc(tplId, "ZHEJIANG", 3, 100, "100")));
        // 商品金额 98.99 不包邮
        assertEquals(0, new BigDecimal("9.00").compareTo(calc(tplId, "ZHEJIANG", 3, 100, "98.99")));

        // 重量模板：首重 500g 8 元，续重 500g 3 元；1200g => 8 + 2*3 = 14
        Map<String, Object> weightBody = new LinkedHashMap<>();
        weightBody.put("name", "按重运费");
        weightBody.put("chargeType", "WEIGHT");
        weightBody.put("freeEnabled", false);
        weightBody.put("rules", List.of(Map.of("regionCodes", "ALL", "firstUnit", 500,
                "firstPrice", new BigDecimal("8.00"), "additionalUnit", 500,
                "additionalPrice", new BigDecimal("3.00"), "freeEnabled", false)));
        MvcResult wRes = mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(weightBody)))
                .andExpect(status().isOk()).andReturn();
        long weightTplId = json(wRes).path("data").path("id").asLong();
        assertEquals(0, new BigDecimal("14.00").compareTo(calc(weightTplId, "ZHEJIANG", 1, 1200, "10")));
        assertEquals(0, new BigDecimal("8.00").compareTo(calc(weightTplId, "ZHEJIANG", 1, 500, "10")));

        // 缺少默认 ALL 规则被拒
        Map<String, Object> badBody = new LinkedHashMap<>();
        badBody.put("name", "缺默认规则");
        badBody.put("chargeType", "PIECE");
        badBody.put("freeEnabled", false);
        badBody.put("rules", List.of(Map.of("regionCodes", "GUANGDONG", "firstUnit", 1,
                "firstPrice", new BigDecimal("5.00"), "additionalUnit", 1,
                "additionalPrice", new BigDecimal("2.00"), "freeEnabled", false)));
        mockMvc.perform(post("/api/shops/" + shopId + "/freight-templates").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(badBody)))
                .andExpect(status().isBadRequest());

        // 其他商家不能看该店铺运费模板
        String otherName = uniq("other");
        registerAndLogin(otherName);
        MockHttpSession other = login(otherName, "Passw0rd123");
        mockMvc.perform(get("/api/shops/" + shopId + "/freight-templates").session(other))
                .andExpect(status().isForbidden());
    }

    @Test
    void productLifecycleReviewAndIsolation() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        long tplId = createFreightTemplate(owner, shopId);
        MockHttpSession admin = login("admin", "Admin@123456");

        // 参数校验：SKU 规格缺失被拒
        Map<String, Object> bad = physicalProductReq(tplId);
        bad.put("name", "非法规格商品");
        bad.put("skus", List.of(Map.of("skuCode", "X", "spec", Map.of(), "price", 10)));
        mockMvc.perform(post("/api/shops/" + shopId + "/products").session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(bad)))
                .andExpect(status().isBadRequest());

        long spuId = createProduct(owner, shopId, physicalProductReq(tplId));
        // 详情：2 个 SKU，库存初始值正确
        mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.skus.length()").value(2))
                .andExpect(jsonPath("$.data.skus[0].available").value(10));

        // 草稿不会出现在公开列表
        mockMvc.perform(get("/api/mall/products/" + spuId)).andExpect(status().isNotFound());

        // 提交审核
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("PENDING_REVIEW"));
        // 审核中不能编辑
        mockMvc.perform(put("/api/shops/" + shopId + "/products/" + spuId).session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(physicalProductReq(tplId))))
                .andExpect(status().isBadRequest());

        // 平台待审核列表可查到
        MvcResult pending = mockMvc.perform(get("/api/admin/products?status=PENDING_REVIEW&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        boolean found = false;
        for (JsonNode n : json(pending).path("data").path("list")) {
            if (n.path("id").asLong() == spuId) {
                found = true;
            }
        }
        assertTrue(found, "平台待审核列表应包含新提交商品");

        // 驳回必须填写原因
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":false}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":false,\"reason\":\"主图不清晰\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        // 驳回后可编辑并重新提交
        mockMvc.perform(put("/api/shops/" + shopId + "/products/" + spuId).session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(physicalProductReq(tplId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("REJECTED"));
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("PENDING_REVIEW"));
        // 通过
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));
        // 重复审核被拒
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isBadRequest());
        // 上架
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("ON_SALE"));
        // 公开详情可见
        mockMvc.perform(get("/api/mall/products/" + spuId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cardKey").value(false))
                .andExpect(jsonPath("$.data.skus.length()").value(2))
                .andExpect(jsonPath("$.data.skus[0].available").value(10));
        // 公开列表关键词可搜到
        mockMvc.perform(get("/api/mall/products").param("keyword", "测试手机"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].id").exists());

        // 商家编辑已上架商品 => 回到待审核并从前台消失
        Map<String, Object> edited = physicalProductReq(tplId);
        edited.put("name", "测试手机-改");
        mockMvc.perform(put("/api/shops/" + shopId + "/products/" + spuId).session(owner)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(edited)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("PENDING_REVIEW"));
        mockMvc.perform(get("/api/mall/products/" + spuId)).andExpect(status().isNotFound());

        // 审核通过后重新上架
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("ON_SALE"));
        // 商家自行下架（approved 保持 true，可再次上架）
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/off-sale").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("OFF_SALE"));
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("ON_SALE"));

        // 平台冻结后前台不可见，解冻需重新审核
        mockMvc.perform(post("/api/admin/products/" + spuId + "/freeze").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"涉嫌违规\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"));
        mockMvc.perform(get("/api/mall/products/" + spuId)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/admin/products/" + spuId + "/unfreeze").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OFF_SALE"))
                .andExpect(jsonPath("$.data.approved").value(false));

        // 数据隔离：其他店铺无权访问
        String otherName = uniq("other");
        registerAndLogin(otherName);
        MockHttpSession other = login(otherName, "Passw0rd123");
        mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(other))
                .andExpect(status().isForbidden());
        // 普通买家不能访问平台审核接口
        mockMvc.perform(get("/api/admin/products").session(other)).andExpect(status().isForbidden());
    }

    @Test
    void virtualCardKeyProductAndInventoryAdjust() throws Exception {
        Object[] ctx = setupOpenShop();
        MockHttpSession owner = (MockHttpSession) ctx[0];
        long shopId = (Long) ctx[1];
        MockHttpSession admin = login("admin", "Admin@123456");

        Map<String, Object> req = new LinkedHashMap<>();
        req.put("categoryId", 502);
        req.put("name", "视频会员月卡");
        req.put("productType", "VIRTUAL");
        req.put("virtualDeliveryType", "CARD_KEY");
        Map<String, Object> sku = new LinkedHashMap<>();
        sku.put("skuCode", "VIP-MONTH");
        sku.put("price", new BigDecimal("15.00"));
        sku.put("initialStock", 5);
        req.put("skus", List.of(sku));
        long spuId = createProduct(owner, shopId, req);

        mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cardKey").value(true));
        MvcResult detail = mockMvc.perform(get("/api/shops/" + shopId + "/products/" + spuId).session(owner))
                .andReturn();
        long skuId = json(detail).path("data").path("skus").get(0).path("id").asLong();

        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/submit").session(owner))
                .andExpect(jsonPath("$.data.spu.status").value("PENDING_REVIEW"));
        mockMvc.perform(post("/api/admin/products/" + spuId + "/review").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approve\":true}"))
                .andExpect(status().isOk());
        // 没有可用卡密时不能上架
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isBadRequest());

        String cardBase = "/api/shops/" + shopId + "/products/" + spuId + "/skus/" + skuId + "/cards";
        // 批量导入：3 条有效 + 1 条批次内重复
        String cards = "VIP-AAA-001\nVIP-BBB-002\nVIP-CCC-003\n\nVIP-AAA-001";
        mockMvc.perform(post(cardBase + "/import").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cards", cards))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(3))
                .andExpect(jsonPath("$.data.duplicated").value(1))
                .andExpect(jsonPath("$.data.available").value(3));
        // 再次导入：已存在的全部去重
        mockMvc.perform(post(cardBase + "/import").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("cards",
                                List.of("VIP-AAA-001", "VIP-DDD-004")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1))
                .andExpect(jsonPath("$.data.duplicated").value(1))
                .andExpect(jsonPath("$.data.available").value(4));

        // 上架成功，公开详情显示卡密可用数（库存 5 与卡密 4 取小 = 4）
        mockMvc.perform(post("/api/shops/" + shopId + "/products/" + spuId + "/publish").session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spu.status").value("ON_SALE"));
        mockMvc.perform(get("/api/mall/products/" + spuId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cardKey").value(true))
                .andExpect(jsonPath("$.data.skus[0].available").value(4));

        // 卡密列表与统计
        mockMvc.perform(get(cardBase).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.stats.available").value(4));
        // 作废一条
        MvcResult listRes = mockMvc.perform(get(cardBase).session(owner)).andReturn();
        long cardId = json(listRes).path("data").path("list").get(0).path("id").asLong();
        mockMvc.perform(post(cardBase + "/" + cardId + "/void").session(owner)).andExpect(status().isOk());
        // 重复作废被拒
        mockMvc.perform(post(cardBase + "/" + cardId + "/void").session(owner)).andExpect(status().isConflict());
        mockMvc.perform(get(cardBase).session(owner))
                .andExpect(jsonPath("$.data.stats.available").value(3))
                .andExpect(jsonPath("$.data.stats.void").value(1));

        // 库存调整与流水
        String invBase = "/api/shops/" + shopId + "/skus/" + skuId + "/inventory";
        mockMvc.perform(get(invBase).session(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(5));
        mockMvc.perform(post(invBase + "/adjust").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changeType\":\"INBOUND\",\"quantity\":10,\"remark\":\"补货\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(15));
        mockMvc.perform(post(invBase + "/adjust").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changeType\":\"OUTBOUND\",\"quantity\":3,\"remark\":\"盘亏\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(12));
        // 出库超过可售库存 => 409
        mockMvc.perform(post(invBase + "/adjust").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changeType\":\"OUTBOUND\",\"quantity\":999,\"remark\":\"超卖测试\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get(invBase).session(owner))
                .andExpect(jsonPath("$.data.available").value(12));
        // 流水：初始化 INBOUND + 补货 INBOUND + 盘亏 ADJUST >= 3 条
        MvcResult flows = mockMvc.perform(get(invBase + "/flows").session(owner)).andExpect(status().isOk()).andReturn();
        assertTrue(json(flows).path("data").size() >= 3);
    }
}