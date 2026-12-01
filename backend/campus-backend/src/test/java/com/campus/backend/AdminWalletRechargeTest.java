package com.campus.backend;

import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A6 管理员指定用户充值测试。
 *
 * <p>只连接 campus_second_hand_test；所有账号使用 S3B2_WALLET_ 前缀并清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class AdminWalletRechargeTest {

    private static final String PREFIX = "S3B2_WALLET_";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private final List<Long> createdUserIds = new ArrayList<>();

    private long adminId;
    private long normalUserId;
    private long pendingUserId;

    private String adminToken;
    private String normalToken;

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals(
                TestDatabaseGuard.REQUIRED_DATABASE,
                jdbc.queryForObject("SELECT DATABASE()", String.class)
        );

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        adminId = createUser(PREFIX + "admin", "ADMIN", "ACTIVE");
        normalUserId = createUser(PREFIX + "user", "USER", "ACTIVE");
        pendingUserId = createUser(PREFIX + "pending", "USER", "PENDING");

        adminToken = jwtUtil.generateToken(adminId, PREFIX + "admin");
        normalToken = jwtUtil.generateToken(normalUserId, PREFIX + "user");
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    @Test
    void shouldReturn401WhenNoToken() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(normalUserId, "10.00", "REQ-NO-TOKEN-001")))
                .andExpect(status().isUnauthorized());

        assertEquals(0, walletCount(normalUserId));
    }

    @Test
    void shouldReturn403WhenNormalUserRecharges() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + normalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(normalUserId, "10.00", "REQ-NORMAL-001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("没有管理员权限"));

        assertEquals(0, walletCount(normalUserId));
        assertEquals(0, recordCount(normalUserId));
    }

    @Test
    void shouldRechargeTargetUserAsAdmin() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(normalUserId, "100.00", "REQ-ADMIN-0001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.targetUserId")
                        .value((int) normalUserId))
                .andExpect(jsonPath("$.data.balance").value(100.00));

        assertEquals(0, new BigDecimal("100.00").compareTo(
                balanceOf(normalUserId)));

        assertEquals(1, recordCount(normalUserId));

        String[] record = jdbc.queryForObject(
                "SELECT record_type, business_no, amount FROM wallet_record "
                        + "WHERE user_id = ?",
                (rs, rowNum) -> new String[]{
                        rs.getString("record_type"),
                        rs.getString("business_no"),
                        rs.getBigDecimal("amount").toPlainString()
                },
                normalUserId
        );

        assertEquals("ADMIN_RECHARGE", record[0]);
        assertEquals("ADMIN-RECHARGE-REQ-ADMIN-0001", record[1]);
        assertEquals("100.00", record[2]);
    }

    @Test
    void shouldRejectDuplicateRequestNoWithoutDoubleRecharge()
            throws Exception {

        String payload = body(normalUserId, "50.00", "REQ-DUP-00001");

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("重复的充值请求，请勿重复提交"));

        assertEquals(0, new BigDecimal("50.00").compareTo(
                balanceOf(normalUserId)));
        assertEquals(1, recordCount(normalUserId));
    }

    @Test
    void shouldRejectInactiveTargetUser() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(pendingUserId, "10.00", "REQ-PENDING-01")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("目标用户状态异常，无法充值"));

        assertEquals(0, walletCount(pendingUserId));
    }

    @Test
    void shouldRejectNonExistingTargetUser() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(999999999L, "10.00", "REQ-MISSING-01")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("目标用户不存在"));
    }

    @Test
    void shouldRejectInvalidAmounts() throws Exception {

        String[] payloads = {
                body(normalUserId, "0", "REQ-ZERO-0001"),
                body(normalUserId, "-1.00", "REQ-NEG-00001"),
                body(normalUserId, "1.234", "REQ-SCALE-001"),
                body(normalUserId, "10000.01", "REQ-MAX-00001")
        };

        for (String payload : payloads) {

            mockMvc.perform(post("/admin/wallet/recharge")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest());
        }

        assertEquals(0, walletCount(normalUserId));
        assertEquals(0, recordCount(normalUserId));
    }

    @Test
    void shouldRejectBlankRequestNo() throws Exception {

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(normalUserId, "10.00", "")))
                .andExpect(status().isBadRequest());

        assertEquals(0, walletCount(normalUserId));
    }

    @Test
    void shouldRemoveSelfRechargeEndpoint() throws Exception {

        // 旧的自助充值接口已删除；请求必须失败且不产生任何余额或流水
        int httpStatus = mockMvc.perform(post("/wallet/recharge")
                        .header("Authorization", "Bearer " + normalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100.00}"))
                .andReturn()
                .getResponse()
                .getStatus();

        assertTrue(
                httpStatus >= 400,
                "旧自助充值接口必须不可用，实际状态码=" + httpStatus
        );

        assertEquals(0, walletCount(normalUserId));
        assertEquals(0, recordCount(normalUserId));
    }

    // ==================== 辅助 ====================

    private long createUser(String username, String role, String status) {

        jdbc.update(
                "INSERT INTO sys_user(username, password, real_name, role, status) "
                        + "VALUES (?, ?, ?, ?, ?)",
                username,
                "test-password",
                "S3B2 充值测试用户",
                role,
                status
        );

        Long id = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);

        createdUserIds.add(id);

        return id;
    }

    private String body(long targetUserId, String amount, String requestNo) {
        return "{\"targetUserId\":" + targetUserId
                + ",\"amount\":" + amount
                + ",\"requestNo\":\"" + requestNo + "\"}";
    }

    private BigDecimal balanceOf(long userId) {

        List<BigDecimal> balances = jdbc.queryForList(
                "SELECT balance FROM wallet WHERE user_id = ?",
                BigDecimal.class,
                userId
        );

        return balances.isEmpty() ? BigDecimal.ZERO : balances.get(0);
    }

    private int walletCount(long userId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM wallet WHERE user_id = ?",
                Integer.class,
                userId
        );
    }

    private int recordCount(long userId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM wallet_record WHERE user_id = ?",
                Integer.class,
                userId
        );
    }

    private void cleanTestData() {

        List<Long> userIds = jdbc.queryForList(
                "SELECT id FROM sys_user WHERE username LIKE ?",
                Long.class,
                PREFIX + "%"
        );

        for (Long userId : userIds) {
            jdbc.update(
                    "DELETE FROM wallet_record WHERE user_id = ?",
                    userId
            );
            jdbc.update("DELETE FROM wallet WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }

        createdUserIds.clear();
    }
}
