package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员用户管理测试。
 *
 * <p>使用 test Profile + 数据库守卫，只连接 campus_second_hand_test，
 * 所有测试账号以 S3B1_ 前缀创建并在结束后清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class AdminUserManagementTest {

    private static final String PREFIX = "S3B1_";

    private static final String ADMIN_USERNAME = PREFIX + "admin";
    private static final String ACTOR_USERNAME = PREFIX + "actor";
    private static final String CLEAN_USERNAME = PREFIX + "clean";
    private static final String ORDER_USERNAME = PREFIX + "order";

    private static final String ORDER_NO =
            "S3B1_ORDER_" + System.currentTimeMillis();

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private WalletMapper walletMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User admin;
    private User actor;
    private User cleanUser;
    private User orderUser;

    private String adminToken;
    private String actorToken;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        admin = createUser(ADMIN_USERNAME, "ADMIN", "ACTIVE");
        actor = createUser(ACTOR_USERNAME, "USER", "ACTIVE");
        cleanUser = createUser(CLEAN_USERNAME, "USER", "PENDING");
        orderUser = createUser(ORDER_USERNAME, "USER", "ACTIVE");

        Wallet wallet = new Wallet();
        wallet.setUserId(cleanUser.getId());
        wallet.setBalance(new BigDecimal("0.00"));
        walletMapper.insert(wallet);

        Order order = new Order();
        order.setOrderNo(ORDER_NO);
        order.setUserId(orderUser.getId());
        order.setTotalAmount(new BigDecimal("10.00"));
        order.setStatus("PAID");
        order.setCreatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        adminToken = jwtUtil.generateToken(
                admin.getId(), admin.getUsername());
        actorToken = jwtUtil.generateToken(
                actor.getId(), actor.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 查询 ====================

    @Test
    void shouldReturn401WhenNoToken() throws Exception {

        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturn403WhenNormalUserListsUsers() throws Exception {

        mockMvc.perform(get("/admin/users")
                        .header("Authorization", "Bearer " + actorToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("没有管理员权限"));
    }

    @Test
    void shouldReturnAllUsersWithoutPasswordForAdmin() throws Exception {

        mockMvc.perform(get("/admin/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[*].username",
                        hasItem(ACTOR_USERNAME)))
                .andExpect(jsonPath("$.data[*].password").doesNotExist());
    }

    // ==================== 修改 ====================

    @Test
    void shouldUpdateUserProfileAsAdmin() throws Exception {

        mockMvc.perform(put("/admin/users/" + actor.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"管理员修改\","
                                + "\"phone\":\"13900000009\","
                                + "\"city\":\"上海\","
                                + "\"gender\":\"女\","
                                + "\"bankAccount\":\"1234567890123456\","
                                + "\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.city").value("上海"))
                .andExpect(jsonPath("$.data.gender").value("女"));

        User updated = userMapper.selectById(actor.getId());

        assertEquals("管理员修改", updated.getRealName());
        assertEquals("上海", updated.getCity());
        assertEquals("女", updated.getGender());
        assertEquals("1234567890123456", updated.getBankAccount());
    }

    @Test
    void shouldReturn403WhenNormalUserUpdatesUser() throws Exception {

        mockMvc.perform(put("/admin/users/" + cleanUser.getId())
                        .header("Authorization", "Bearer " + actorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"越权修改\"}"))
                .andExpect(status().isForbidden());

        assertEquals("S3B1 用户",
                userMapper.selectById(cleanUser.getId()).getRealName());
    }

    @Test
    void shouldRejectUpdatingAdminAccount() throws Exception {

        mockMvc.perform(put("/admin/users/" + admin.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"realName\":\"篡改管理员\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("不能修改管理员账号"));
    }

    @Test
    void shouldRejectInvalidBankAccountWhenAdminUpdates()
            throws Exception {

        mockMvc.perform(put("/admin/users/" + actor.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccount\":\"12345\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("银行账号必须为16位数字"));
    }

    // ==================== 删除 ====================

    @Test
    void shouldDeleteCleanUserAndEmptyWallet() throws Exception {

        mockMvc.perform(delete("/admin/users/" + cleanUser.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertNull(userMapper.selectById(cleanUser.getId()));

        assertEquals(0L, walletMapper.selectCount(
                new QueryWrapper<Wallet>()
                        .eq("user_id", cleanUser.getId())),
                "空钱包应随用户一并清理");
    }

    @Test
    void shouldRejectDeletingUserWithOrders() throws Exception {

        mockMvc.perform(delete("/admin/users/" + orderUser.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("该用户存在订单记录，不能删除"));

        assertNotNull(userMapper.selectById(orderUser.getId()),
                "有关联订单的用户不能被删除");
    }

    @Test
    void shouldReturn403WhenNormalUserDeletesUser() throws Exception {

        mockMvc.perform(delete("/admin/users/" + cleanUser.getId())
                        .header("Authorization", "Bearer " + actorToken))
                .andExpect(status().isForbidden());

        assertNotNull(userMapper.selectById(cleanUser.getId()));
    }

    @Test
    void shouldRejectDeletingAdminAccount() throws Exception {

        mockMvc.perform(delete("/admin/users/" + admin.getId())
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        assertNotNull(userMapper.selectById(admin.getId()));
    }

    // ==================== 测试辅助 ====================

    private User createUser(
            String username,
            String role,
            String status) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S3B1 用户");
        user.setPhone("13800000001");
        user.setEmail(username + "@test.com");
        user.setRole(role);
        user.setStatus(status);

        userMapper.insert(user);

        return user;
    }

    private void cleanTestData() {

        orderMapper.delete(
                new QueryWrapper<Order>()
                        .likeRight("order_no", "S3B1_ORDER_"));

        List<User> users = userMapper.selectList(
                new QueryWrapper<User>()
                        .likeRight("username", PREFIX));

        for (User user : users) {
            walletMapper.delete(
                    new QueryWrapper<Wallet>()
                            .eq("user_id", user.getId()));
        }

        userMapper.delete(
                new QueryWrapper<User>()
                        .likeRight("username", PREFIX));
    }
}
