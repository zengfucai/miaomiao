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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 阶段 1 集成测试：注册登录、RBAC 权限、商家入驻审核、多店铺、店铺员工隔离。
 * 每个测试在事务内执行并回滚，不污染开发数据库。
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Phase1IntegrationTest {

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

    private void register(String username, String password, String roleType, int expectStatus) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "username", username,
                "password", password,
                "nickname", username,
                "roleType", roleType
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(expectStatus));
    }

    private MockHttpSession login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private JsonNode loginJson(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return json(result);
    }

    private Long approveMerchantFor(String adminSessionUsername, String applicantUsername) throws Exception {
        MockHttpSession admin = login(adminSessionUsername, "Admin@123456");
        register(applicantUsername, "Passw0rd123", "BUYER", 200);
        MockHttpSession applicant = login(applicantUsername, "Passw0rd123");
        String applyBody = objectMapper.writeValueAsString(Map.of(
                "merchantName", "测试商家-" + applicantUsername,
                "merchantType", "INDIVIDUAL",
                "contactName", "张三",
                "contactPhone", "13800138000"
        ));
        mockMvc.perform(post("/api/merchant/apply")
                        .session(applicant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        MvcResult list = mockMvc.perform(get("/api/admin/merchant-applications?status=PENDING&size=100")
                        .session(admin))
                .andExpect(status().isOk())
                .andReturn();
        Long appId = null;
        for (JsonNode node : json(list).path("data").path("list")) {
            if (applicantUsername.equals(node.path("applicantUsername").asText())) {
                appId = node.path("id").asLong();
            }
        }
        assertNotNull(appId, "应能查到待审核的入驻申请");
        mockMvc.perform(post("/api/admin/merchant-applications/" + appId + "/approve").session(admin))
                .andExpect(status().isOk());
        return appId;
    }

    // ------------------------------------------------------------------

    @Test
    void registerValidationAndDuplicate() throws Exception {
        String username = uniq("buyer");
        register(username, "Passw0rd123", "BUYER", 200);
        // 重复用户名
        register(username, "Passw0rd123", "BUYER", 400);
        // 弱密码
        register(uniq("weak"), "123456", "BUYER", 400);
        // 非法用户名
        register("a b", "Passw0rd123", "BUYER", 400);
    }

    @Test
    void loginAndIdentity() throws Exception {
        String username = uniq("merchant");
        register(username, "Passw0rd123", "MERCHANT", 200);

        // 错误密码
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", username, "password", "WrongPass1"))))
                .andExpect(status().isBadRequest());

        JsonNode data = loginJson(username, "Passw0rd123").path("data");
        List<String> roles = objectMapper.convertValue(data.path("roles"), List.class);
        assertTrue(roles.contains("BUYER"), "商家同时具备买家身份");
        assertTrue(roles.contains("MERCHANT"));
    }

    @Test
    void unauthenticatedAndBuyerCannotAccessAdmin() throws Exception {
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/overview")).andExpect(status().isUnauthorized());

        String username = uniq("buyer");
        register(username, "Passw0rd123", "BUYER", 200);
        MockHttpSession buyer = login(username, "Passw0rd123");

        mockMvc.perform(get("/api/auth/me").session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value("BUYER"));
        mockMvc.perform(get("/api/admin/overview").session(buyer)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").session(buyer)).andExpect(status().isForbidden());
    }

    @Test
    void merchantApplyReviewAndDuplicateProtection() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String username = uniq("applicant");
        register(username, "Passw0rd123", "BUYER", 200);
        MockHttpSession applicant = login(username, "Passw0rd123");

        String applyBody = objectMapper.writeValueAsString(Map.of(
                "merchantName", "小王杂货铺",
                "merchantType", "INDIVIDUAL",
                "contactName", "王小明",
                "contactPhone", "13800138000"
        ));
        mockMvc.perform(post("/api/merchant/apply").session(applicant)
                        .contentType(MediaType.APPLICATION_JSON).content(applyBody))
                .andExpect(status().isOk());
        // 重复申请被拒
        mockMvc.perform(post("/api/merchant/apply").session(applicant)
                        .contentType(MediaType.APPLICATION_JSON).content(applyBody))
                .andExpect(status().isBadRequest());

        // 未审核时不能创建店铺
        mockMvc.perform(post("/api/merchant/shops").session(applicant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"测试店铺\"}"))
                .andExpect(status().isBadRequest());

        MvcResult list = mockMvc.perform(get("/api/admin/merchant-applications?status=PENDING&size=100").session(admin))
                .andExpect(status().isOk()).andReturn();
        Long appId = null;
        for (JsonNode node : json(list).path("data").path("list")) {
            if (username.equals(node.path("applicantUsername").asText())) {
                appId = node.path("id").asLong();
            }
        }
        assertNotNull(appId);

        mockMvc.perform(post("/api/admin/merchant-applications/" + appId + "/approve").session(admin))
                .andExpect(status().isOk());
        // 重复审核被拒（幂等保护）
        mockMvc.perform(post("/api/admin/merchant-applications/" + appId + "/approve").session(admin))
                .andExpect(status().isBadRequest());

        // 审核通过后获得 MERCHANT 角色，可以开店
        mockMvc.perform(get("/api/auth/me").session(applicant))
                .andExpect(jsonPath("$.data.roles").value(org.hamcrest.Matchers.hasItem("MERCHANT")));
        mockMvc.perform(post("/api/merchant/shops").session(applicant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"小王一号店\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        // 多店铺
        mockMvc.perform(post("/api/merchant/shops").session(applicant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"小王二号店\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/merchant/shops").session(applicant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void shopStaffRbacAndDataIsolation() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String ownerName = uniq("owner");
        approveMerchantFor("admin", ownerName);
        MockHttpSession owner = login(ownerName, "Passw0rd123");

        // 开店
        MvcResult shopRes = mockMvc.perform(post("/api/merchant/shops").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"测试隔离店铺\"}"))
                .andExpect(status().isOk()).andReturn();
        long shopId = json(shopRes).path("data").path("id").asLong();

        // 创建员工账号
        String staffName = uniq("staff");
        register(staffName, "Passw0rd123", "BUYER", 200);
        MockHttpSession staff = login(staffName, "Passw0rd123");

        // 未被邀请前，员工无法访问店铺（403）
        mockMvc.perform(get("/api/shops/" + shopId).session(staff)).andExpect(status().isForbidden());

        // 邀请为商品运营（无店铺设置、无员工管理权限）
        mockMvc.perform(post("/api/shops/" + shopId + "/staff").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", staffName, "roleCode", "SHOP_PRODUCT", "title", "商品专员"))))
                .andExpect(status().isOk());

        // 员工可查看店铺
        mockMvc.perform(get("/api/shops/" + shopId).session(staff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shopName").value("测试隔离店铺"));
        // 但修改店铺资料被拒（无 shop:setting:manage）
        mockMvc.perform(put("/api/shops/" + shopId).session(staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"篡改店名\"}"))
                .andExpect(status().isForbidden());
        // 查看/邀请员工也被拒（无 shop:staff:manage）
        mockMvc.perform(get("/api/shops/" + shopId + "/staff").session(staff)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/shops/" + shopId + "/staff").session(staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", ownerName, "roleCode", "SHOP_SERVICE"))))
                .andExpect(status().isForbidden());

        // 负责人可以修改店铺
        mockMvc.perform(put("/api/shops/" + shopId).session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"改名成功店铺\",\"announcement\":\"欢迎光临\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shopName").value("改名成功店铺"));

        // 不能通过邀请分配 SHOP_OWNER
        mockMvc.perform(post("/api/shops/" + shopId + "/staff").session(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("username", staffName, "roleCode", "SHOP_OWNER"))))
                .andExpect(status().isBadRequest());

        // 其他商家的店铺数据隔离：另一个商家访问该店铺必须 403
        String otherOwner = uniq("other");
        approveMerchantFor("admin", otherOwner);
        MockHttpSession other = login(otherOwner, "Passw0rd123");
        mockMvc.perform(get("/api/shops/" + shopId).session(other)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/shops/" + shopId).session(other)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shopName\":\"越权修改\"}"))
                .andExpect(status().isForbidden());

        // 平台审核店铺
        mockMvc.perform(post("/api/admin/shops/" + shopId + "/approve").session(admin)).andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/shops/" + shopId + "/approve").session(admin)).andExpect(status().isBadRequest());

        // 移除员工后立即失去访问权限
        MvcResult staffList = mockMvc.perform(get("/api/shops/" + shopId + "/staff").session(owner))
                .andExpect(status().isOk()).andReturn();
        long staffId = -1;
        for (JsonNode node : json(staffList).path("data")) {
            if (staffName.equals(node.path("username").asText())) {
                staffId = node.path("id").asLong();
            }
        }
        assertTrue(staffId > 0);
        mockMvc.perform(delete("/api/shops/" + shopId + "/staff/" + staffId).session(owner))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/shops/" + shopId).session(staff)).andExpect(status().isForbidden());
    }

    @Test
    void platformRoleIsolation() throws Exception {
        MockHttpSession admin = login("admin", "Admin@123456");
        String opName = uniq("op");
        register(opName, "Passw0rd123", "BUYER", 200);

        // 找到用户 id 并授予 PLATFORM_OPERATOR
        MvcResult users = mockMvc.perform(get("/api/admin/users?keyword=" + opName).session(admin))
                .andExpect(status().isOk()).andReturn();
        long userId = json(users).path("data").path("list").get(0).path("id").asLong();

        mockMvc.perform(put("/api/admin/users/" + userId + "/platform-roles").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"PLATFORM_OPERATOR\"]}"))
                .andExpect(status().isOk());

        MockHttpSession op = login(opName, "Passw0rd123");
        // 运营可以看总览、管理用户
        mockMvc.perform(get("/api/admin/overview").session(op)).andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/users").session(op)).andExpect(status().isOk());
        // 运营不能管理角色权限（属于超管）
        mockMvc.perform(get("/api/admin/roles").session(op)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/users/" + userId + "/platform-roles").session(op)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"SUPER_ADMIN\"]}"))
                .andExpect(status().isForbidden());
        // 运营不能删除最后一个超级管理员
        MvcResult admins = mockMvc.perform(get("/api/admin/users?keyword=admin").session(admin)).andReturn();
        long adminId = -1;
        for (JsonNode node : json(admins).path("data").path("list")) {
            if ("admin".equals(node.path("username").asText())) {
                adminId = node.path("id").asLong();
            }
        }
        assertTrue(adminId > 0);
        mockMvc.perform(put("/api/admin/users/" + adminId + "/platform-roles").session(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[]}"))
                .andExpect(status().isBadRequest());
    }
}