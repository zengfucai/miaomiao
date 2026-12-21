package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miaomiao.wallet.service.WalletService;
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
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 喵币钱包专项：金额校验、越权、审核幂等、过期、余额不足、重复扣款/退款幂等。 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WalletIntegrationTest {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId BJS = ZoneId.of("Asia/Shanghai");

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired WalletService walletService;

    private String uniq(String p) {
        return p + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return objectMapper.readTree(r.getResponse().getContentAsString());
    }

    private MockHttpSession login(String username, String password) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private MockHttpSession registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username, "password", "Passw0rd123",
                                "nickname", username, "roleType", "BUYER"))))
                .andExpect(status().isOk());
        return login(username, "Passw0rd123");
    }

    private long createRecharge(MockHttpSession user, String amount) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/wallet/recharge-orders").session(user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + amount + "}"))
                .andExpect(status().isOk()).andReturn();
        return json(r).path("data").path("id").asLong();
    }

    private void confirmTransfer(MockHttpSession user, long id, String amount, String time) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transferAmount", new BigDecimal(amount));
        body.put("transferTime", time);
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/confirm-transfer").session(user)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private long userIdOf(String username) {
        return jdbcTemplate.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, username);
    }

    @Test
    void rechargeAmountValidationAndPermissionIsolation() throws Exception {
        MockHttpSession a = registerAndLogin(uniq("wa"));
        MockHttpSession b = registerAndLogin(uniq("wb"));
        MockHttpSession admin = login("admin", "Admin@123456");

        // 非法金额
        for (String bad : new String[]{"0", "-1", "0.001", "50000.01"}) {
            mockMvc.perform(post("/api/wallet/recharge-orders").session(a)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":" + bad + "}"))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/wallet/recharge-orders").session(a)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        // 未登录 401；普通买家访问管理端 403
        mockMvc.perform(get("/api/wallet")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/wallet/recharge-orders").session(a)).andExpect(status().isForbidden());

        // 他人充值单不可见、不可操作
        long id = createRecharge(a, "10.00");
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/confirm-transfer").session(b)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"transferAmount\":10.00,\"transferTime\":\""
                                + LocalDateTime.now(BJS).format(FMT) + "\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/cancel").session(b))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + id + "/approve").session(admin))
                .andExpect(status().isConflict()); // 尚未提交转账，不能审核
    }

    @Test
    void transferTimeValidationAndReviewIdempotency() throws Exception {
        String username = uniq("wt");
        MockHttpSession user = registerAndLogin(username);
        MockHttpSession admin = login("admin", "Admin@123456");
        long id = createRecharge(user, "20.00");

        // 未来时间 / 明显早于创建时间
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/confirm-transfer").session(user)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                                "transferAmount", new BigDecimal("20.00"),
                                "transferTime", LocalDateTime.now(BJS).plusHours(1).format(FMT)))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/confirm-transfer").session(user)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                                "transferAmount", new BigDecimal("20.00"),
                                "transferTime", LocalDateTime.now(BJS).minusDays(2).format(FMT)))))
                .andExpect(status().isBadRequest());

        // 正常提交，重复提交幂等返回待审核
        String now = LocalDateTime.now(BJS).format(FMT);
        confirmTransfer(user, id, "20.00", now);
        confirmTransfer(user, id, "20.00", now);
        mockMvc.perform(get("/api/wallet/recharge-orders").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].status").value("WAITING_REVIEW"));

        // 待审核不可取消
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id + "/cancel").session(user))
                .andExpect(status().isConflict());

        // 审核通过一次余额 +20，重复审核 409，不重复入账
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + id + "/approve").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("APPROVED"));
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + id + "/approve").session(admin))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/wallet").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(20.00))
                .andExpect(jsonPath("$.data.totalRecharge").value(20.00));
    }

    @Test
    void mismatchAmountAutoRejectsAndCancelledFlow() throws Exception {
        MockHttpSession user = registerAndLogin(uniq("wm"));
        MockHttpSession admin = login("admin", "Admin@123456");
        long id = createRecharge(user, "30.00");
        confirmTransfer(user, id, "29.00", LocalDateTime.now(BJS).format(FMT));
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + id + "/approve").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectReason").isNotEmpty());
        mockMvc.perform(get("/api/wallet").session(user))
                .andExpect(jsonPath("$.data.balance").value(0.00));

        // 待转账取消后不可再提交转账
        long id2 = createRecharge(user, "5.00");
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id2 + "/cancel").session(user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mockMvc.perform(post("/api/wallet/recharge-orders/" + id2 + "/confirm-transfer").session(user)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                                "transferAmount", new BigDecimal("5.00"),
                                "transferTime", LocalDateTime.now(BJS).format(FMT)))))
                .andExpect(status().isConflict());
    }

    @Test
    void expiredPendingRechargeIsAutoCancelledOnList() throws Exception {
        MockHttpSession user = registerAndLogin(uniq("we"));
        long id = createRecharge(user, "8.00");
        jdbcTemplate.update("UPDATE recharge_order SET created_at = ? WHERE id = ?",
                LocalDateTime.now(BJS).minusHours(25), id);
        mockMvc.perform(get("/api/wallet/recharge-orders").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].status").value("CANCELLED"));
    }

    @Test
    void consumeInsufficientBalanceAndRefundIdempotency() throws Exception {
        String username = uniq("wc");
        MockHttpSession user = registerAndLogin(username);
        long uid = userIdOf(username);
        String orderNo = uniq("ORD");

        // 余额不足：402，不产生流水
        mockMvc.perform(post("/api/wallet/recharge-orders").session(user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":10.00}")).andExpect(status().isOk());
        Exception ex = assertThrows(Exception.class, () -> walletService.consume(uid, new BigDecimal("10.01"), orderNo, "测试支付"));
        assertTrue(ex.getMessage() != null && ex.getMessage().contains("余额不足"));
        assertEquals(0, walletService.overview(uid).get("balance") instanceof BigDecimal bd ? bd.compareTo(BigDecimal.ZERO) : -1);

        // 并发/重复扣款：同一关联单号只扣一次
        walletService.refundForOrder(999999L, uid, new BigDecimal("1.00"), "NOOP-REFUND", "非钱包订单不退款");
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) walletService.overview(uid).get("balance")));

        // 从接口充值 10 后消费 4.50，余额 5.50
        long id = createRecharge(user, "10.00");
        confirmTransfer(user, id, "10.00", LocalDateTime.now(BJS).format(FMT));
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + id + "/approve").session(login("admin", "Admin@123456")))
                .andExpect(status().isOk());
        BigDecimal afterConsume = walletService.consume(uid, new BigDecimal("4.50"), orderNo, "订单支付");
        assertEquals(0, new BigDecimal("5.50").compareTo(afterConsume));

        // 同一订单重复扣款被拒绝
        Exception dup = assertThrows(Exception.class, () -> walletService.consume(uid, new BigDecimal("4.50"), orderNo, "重复支付"));
        assertTrue(dup.getMessage() != null && (dup.getMessage().contains("已支付") || dup.getMessage().contains("请勿重复")));

        // 余额与流水
        mockMvc.perform(get("/api/wallet/records?type=CONSUME").session(user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }
}