package com.miaomiao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 测试辅助：走真实业务链路给买家钱包充值，再用喵币完成订单支付。
 */
final class PaymentTestSupport {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private PaymentTestSupport() {
    }

    static JsonNode topUpWallet(MockMvc mockMvc, ObjectMapper om, MockHttpSession buyer, BigDecimal amount) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/wallet/recharge-orders").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("amount", amount))))
                .andExpect(status().isOk()).andReturn();
        long rechargeId = om.readTree(created.getResponse().getContentAsString()).path("data").path("id").asLong();

        Map<String, Object> confirm = new LinkedHashMap<>();
        confirm.put("transferAmount", amount);
        confirm.put("transferTime", LocalDateTime.now(BUSINESS_ZONE).format(FMT));
        mockMvc.perform(post("/api/wallet/recharge-orders/" + rechargeId + "/confirm-transfer").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsString(confirm)))
                .andExpect(status().isOk());

        MockHttpSession admin = adminSession(mockMvc, om);
        mockMvc.perform(post("/api/admin/wallet/recharge-orders/" + rechargeId + "/approve").session(admin))
                .andExpect(status().isOk());
        return om.readTree(created.getResponse().getContentAsString());
    }

    static JsonNode payWithWallet(MockMvc mockMvc, ObjectMapper om, MockHttpSession buyer, JsonNode order) throws Exception {
        BigDecimal amount = new BigDecimal(order.path("payableAmount").asText());
        topUpWallet(mockMvc, om, buyer, amount);
        long orderId = order.path("id").asLong();
        MvcResult paid = mockMvc.perform(post("/api/orders/" + orderId + "/pay").session(buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"WALLET\"}"))
                .andExpect(status().isOk()).andReturn();
        return om.readTree(paid.getResponse().getContentAsString()).path("data");
    }

    static MockHttpSession adminSession(MockMvc mockMvc, ObjectMapper om) throws Exception {
        String body = om.writeValueAsString(Map.of("username", "admin", "password", "Admin@123456"));
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession) res.getRequest().getSession(false);
    }
}