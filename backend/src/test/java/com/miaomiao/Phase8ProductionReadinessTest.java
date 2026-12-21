package com.miaomiao;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 8 上线准备测试：
 * 1. 权限基线：未登录 401、买家越权访问平台/店铺/财务/支付审核接口 403、跨用户支付隔离 404；
 * 2. 登录暴力破解限流：连续失败 5 次后锁定；
 * 3. 监控与追踪：/actuator/health 公开健康检查 UP、响应携带 X-Request-Id 且支持透传。
 */
@SpringBootTest
@AutoConfigureMockMvc
class Phase8ProductionReadinessTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired(required = false) StringRedisTemplate redis;

    private String uniq(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private MockHttpSession registerAndLogin(String username) throws Exception {
        String reg = objectMapper.writeValueAsString(Map.of(
                "username", username, "password", "Passw0rd123", "nickname", username, "roleType", "BUYER"));
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(reg))
                .andExpect(status().isOk());
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Passw0rd123"));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void unauthenticatedAndBuyerForbiddenMatrix() throws Exception {
        // 未登录：所有业务接口必须 401
        List<String> protectedGets = List.of(
                "/api/auth/me",
                "/api/admin/overview",
                "/api/admin/users",
                "/api/admin/merchant-applications",
                "/api/admin/shops",
                "/api/admin/audit-logs",
                "/api/admin/finance/overview",
                "/api/admin/finance/reconciliations",
                "/api/admin/wallet/recharge-orders",
                "/api/admin/operation/stats",
                "/api/merchant/shops",
                "/api/orders",
                "/api/cart",
                "/api/notifications",
                "/api/chat/conversations"
        );
        for (String path : protectedGets) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }

        MockHttpSession buyer = registerAndLogin(uniq("p8buyer"));
        // 买家越权访问平台后台：全部 403
        for (String path : List.of(
                "/api/admin/overview",
                "/api/admin/users",
                "/api/admin/roles",
                "/api/admin/permissions",
                "/api/admin/merchant-applications",
                "/api/admin/shops",
                "/api/admin/audit-logs",
                "/api/admin/login-logs",
                "/api/admin/finance/overview",
                "/api/admin/finance/settlements",
                "/api/admin/finance/withdrawals",
                "/api/admin/finance/ledger",
                "/api/admin/finance/reconciliations",
                "/api/admin/wallet/recharge-orders",
                "/api/admin/operation/stats",
                "/api/admin/operation/coupons",
                "/api/admin/products/pending")) {
            mockMvc.perform(get(path).session(buyer)).andExpect(status().isForbidden());
        }
        // 买家查看「我的店铺」只返回空列表，不会泄露他人店铺
        mockMvc.perform(get("/api/merchant/shops").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
        // 买家创建店铺必须被拒（未通过商家入驻）
        mockMvc.perform(post("/api/merchant/shops").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"shopName\":\"越权店铺\"}"))
                .andExpect(status().is4xxClientError());

        // 买家访问指定店铺的员工/财务接口：403（与店铺是否存在无关的越权隔离）
        Long shopId = jdbcTemplate.queryForObject("SELECT COALESCE(MIN(id), 1) FROM shop", Long.class);
        mockMvc.perform(get("/api/shops/" + shopId + "/staff").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/shops/" + shopId + "/finance/account").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/shops/" + shopId + "/coupons").session(buyer)).andExpect(status().isForbidden());

        // 买家不能支付/查看不存在的他人订单（统一 404，避免探测他人订单）
        mockMvc.perform(post("/api/orders/999999999/pay").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"WALLET\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/orders/999999999").session(buyer)).andExpect(status().isNotFound());

        // 买家尝试直接调用写接口提升权限/伪造审核：401/403
        mockMvc.perform(post("/api/admin/merchant-applications/1/approve").session(buyer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/finance/withdrawals/1/approve").session(buyer))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginBruteForceIsRateLimited() throws Exception {
        Assumptions.assumeTrue(redis != null, "未配置 Redis，跳过登录限流测试");
        boolean redisUp;
        try {
            redisUp = "PONG".equalsIgnoreCase(redis.getConnectionFactory().getConnection().ping());
        } catch (Exception e) {
            redisUp = false;
        }
        Assumptions.assumeTrue(redisUp, "Redis 不可用，跳过登录限流测试");

        String username = uniq("p8lock");
        registerAndLogin(username);
        String wrong = objectMapper.writeValueAsString(Map.of("username", username, "password", "WrongPass123"));
        // 连续 5 次密码错误
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(wrong))
                    .andExpect(status().isBadRequest());
        }
        // 第 6 次即使密码正确也应被锁定
        String correct = objectMapper.writeValueAsString(Map.of("username", username, "password", "Passw0rd123"));
        MvcResult locked = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(correct))
                .andExpect(status().isBadRequest()).andReturn();
        String msg = locked.getResponse().getContentAsString();
        assertTrue(msg.contains("登录失败次数过多"), "应返回限流提示，实际：" + msg);

        // 清理测试产生的限流键，避免残留
        redis.delete(List.of("mm:login:fail:" + username.toLowerCase(), "mm:login:lock:" + username.toLowerCase()));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(correct))
                .andExpect(status().isOk());
    }

    @Test
    void healthEndpointAndRequestTraceHeader() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        MvcResult home = mockMvc.perform(get("/api/mall/home-content").header("X-Request-Id", "trace-test-001"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "trace-test-001"))
                .andReturn();
        assertNotNull(home.getResponse().getHeader("X-Request-Id"));

        MockHttpSession buyer = registerAndLogin(uniq("p8trace"));
        MvcResult me = mockMvc.perform(get("/api/auth/me").session(buyer))
                .andExpect(status().isOk())
                .andReturn();
        String generated = me.getResponse().getHeader("X-Request-Id");
        assertNotNull(generated);
        assertFalse(generated.isBlank(), "缺少请求追踪 ID");
    }
}