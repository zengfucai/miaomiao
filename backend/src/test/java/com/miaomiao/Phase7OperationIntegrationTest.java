package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.common.BusinessException;
import com.miaomiao.operation.service.OperationService;
import com.miaomiao.order.entity.OrderMain;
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
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阶段 7 运营一期集成测试：平台券创建/领取/分摊/核销/退回、活动、首页配置、
 * 通知未读数、评价权限校验、运营统计、买家越权隔离。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase7OperationIntegrationTest {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired OperationService operationService;

    private String uniq(String prefix) { return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8); }
    private JsonNode json(MvcResult result) throws Exception { return objectMapper.readTree(result.getResponse().getContentAsString()); }

    private MockHttpSession login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private MockHttpSession registerAndLogin(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "Passw0rd123", "nickname", username, "roleType", "BUYER"));
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        return login(username, "Passw0rd123");
    }

    private Map<String, Object> couponBody(String name, String amount, String min) {
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("amount", amount);
        body.put("minAmount", min);
        body.put("totalCount", 2);
        body.put("perUserLimit", 1);
        body.put("startAt", now.minusDays(1).format(FMT));
        body.put("endAt", now.plusDays(7).format(FMT));
        body.put("description", "集成测试券");
        return body;
    }

    @Test
    void adminCoupon_claim_prepareAllocate_useAndRelease() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String buyerName = uniq("p7buyer");
        MockHttpSession buyer = registerAndLogin(buyerName);
        Long buyerId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, buyerName);

        String name = "七天满减券-" + uniq("t");
        MvcResult created = mockMvc.perform(post("/api/admin/operation/coupons").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(couponBody(name, "20", "100"))))
                .andExpect(status().isOk()).andReturn();
        long tplId = json(created).path("data").path("id").asLong();
        assertEquals("PLATFORM", json(created).path("data").path("type").asText());

        // 公开列表可看到
        MvcResult pub = mockMvc.perform(get("/api/mall/coupons")).andExpect(status().isOk()).andReturn();
        boolean found = false;
        for (JsonNode n : json(pub).path("data")) if (n.path("id").asLong() == tplId) found = true;
        assertTrue(found);

        // 未登录领取被拒
        mockMvc.perform(post("/api/coupons/" + tplId + "/claim")).andExpect(status().is4xxClientError());

        MvcResult claimed = mockMvc.perform(post("/api/coupons/" + tplId + "/claim").session(buyer)).andExpect(status().isOk()).andReturn();
        long ucId = json(claimed).path("data").path("id").asLong();
        assertEquals("UNUSED", json(claimed).path("data").path("status").asText());

        // 每人限领 1 张
        MvcResult again = mockMvc.perform(post("/api/coupons/" + tplId + "/claim").session(buyer)).andReturn();
        assertNotEquals(200, again.getResponse().getStatus());

        // 我的券
        MvcResult mine = mockMvc.perform(get("/api/coupons/mine").session(buyer)).andExpect(status().isOk()).andReturn();
        assertEquals(1, json(mine).path("data").size());

        // 跨店分摊：100 / 200，券 20 => 6.67 / 13.33
        Map<Long, BigDecimal> goods = new LinkedHashMap<>();
        goods.put(11L, new BigDecimal("100.00"));
        goods.put(22L, new BigDecimal("200.00"));
        Map<String, Object> prepared = operationService.prepareCoupon(buyerId, ucId, new BigDecimal("300.00"),
                new BigDecimal("10.00"), goods);
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) prepared.get("discount")));
        @SuppressWarnings("unchecked") Map<Long, BigDecimal> alloc = (Map<Long, BigDecimal>) prepared.get("shopDiscounts");
        assertEquals(0, new BigDecimal("6.67").compareTo(alloc.get(11L)));
        assertEquals(0, new BigDecimal("13.33").compareTo(alloc.get(22L)));
        assertEquals(0, new BigDecimal("20.00").compareTo(alloc.get(11L).add(alloc.get(22L))));

        // 核销并退回
        OrderMain order = new OrderMain();
        order.setId(999999L);
        order.setOrderNo("P7TEST" + System.currentTimeMillis());
        operationService.recordCouponUsed(prepared, order);
        assertEquals("USED", jdbcTemplate.queryForObject("SELECT status FROM user_coupon WHERE id = ?", String.class, ucId));
        assertNotNull(operationService.orderCoupon(999999L));
        operationService.releaseCouponForOrder(999999L);
        assertEquals("UNUSED", jdbcTemplate.queryForObject("SELECT status FROM user_coupon WHERE id = ?", String.class, ucId));
        assertEquals("RELEASED", jdbcTemplate.queryForObject("SELECT status FROM order_coupon WHERE order_id = 999999", String.class));
    }

    @Test
    void coupon_thresholdNotMet_andShopScopeIsolation() throws Exception {
        Long buyerId = jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = 'admin'", Long.class);
        String name = "店铺券-" + uniq("t");
        Map<String, Object> body = couponBody(name, "50", "100");
        Map<String, Object> tpl = operationService.createCouponTemplate(1L, null, body);
        Long tplId = ((Number) tpl.get("id")).longValue();
        Map<String, Object> uc = operationService.claimCoupon(buyerId, tplId);
        Long ucId = ((Number) uc.get("id")).longValue();
        Map<Long, BigDecimal> goods = Map.of(11L, new BigDecimal("60.00"), 22L, new BigDecimal("30.00"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> operationService.prepareCoupon(buyerId, ucId, new BigDecimal("90.00"), BigDecimal.ZERO, goods));
        assertTrue(ex.getMessage().contains("门槛"));
        // 别人的券不可用
        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> operationService.prepareCoupon(buyerId + 999999L, ucId, new BigDecimal("110.00"), BigDecimal.ZERO, goods));
        assertTrue(ex2.getMessage().contains("优惠券不存在"));
    }

    @Test
    void buyerForbiddenAdminOperation_homeConfigAndActivityAndStats() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String buyerName = uniq("p7user");
        MockHttpSession buyer = registerAndLogin(buyerName);

        // 买家访问运营后台被拒
        int forbid = mockMvc.perform(get("/api/admin/operation/stats").session(buyer)).andReturn().getResponse().getStatus();
        assertNotEquals(200, forbid);

        // 首页装修读写 + 公开聚合
        Map<String, Object> home = new LinkedHashMap<>();
        home.put("home.banner_title", "阶段七测试标题-" + buyerName);
        home.put("home.notice", "测试公告");
        home.put("home.banners", "[{\"title\":\"测试卡片\",\"link\":\"/coupons\",\"color\":\"#ff7a45\"}]");
        mockMvc.perform(put("/api/admin/operation/home-config").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(home)))
                .andExpect(status().isOk());
        MvcResult pub = mockMvc.perform(get("/api/mall/home-content")).andExpect(status().isOk()).andReturn();
        assertEquals("阶段七测试标题-" + buyerName, json(pub).path("data").path("config").path("home.banner_title").asText());
        // 非法 JSON 被拒
        int bad = mockMvc.perform(put("/api/admin/operation/home-config").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"home.banners\":\"not-json\"}"))
                .andReturn().getResponse().getStatus();
        assertNotEquals(200, bad);

        // 营销活动
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> act = new LinkedHashMap<>();
        act.put("title", "阶段七满减-" + buyerName);
        act.put("type", "FULL_REDUCTION");
        act.put("rule", Map.of("threshold", 100, "reduce", 15));
        act.put("startAt", now.minusHours(1).format(FMT));
        act.put("endAt", now.plusDays(1).format(FMT));
        mockMvc.perform(post("/api/admin/operation/activities").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(act)))
                .andExpect(status().isOk());
        MvcResult pubAct = mockMvc.perform(get("/api/mall/activities")).andExpect(status().isOk()).andReturn();
        assertTrue(json(pubAct).path("data").size() >= 1);

        // 统计接口
        MvcResult stats = mockMvc.perform(get("/api/admin/operation/stats").session(admin)).andExpect(status().isOk()).andReturn();
        assertTrue(json(stats).path("data").has("gmv"));
        assertTrue(json(stats).path("data").has("topSpu"));

        // 未完成订单不可评价（越权/状态校验）
        MvcResult review = mockMvc.perform(post("/api/orders/999999/reviews").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"items\":[{\"orderItemId\":1,\"rating\":5,\"content\":\"好\"}]}"))
                .andReturn();
        assertNotEquals(200, review.getResponse().getStatus());

        // 通知接口可用且鉴权
        mockMvc.perform(get("/api/notifications").session(buyer)).andExpect(status().isOk());
        assertEquals(401, mockMvc.perform(get("/api/notifications")).andReturn().getResponse().getStatus());
    }
}