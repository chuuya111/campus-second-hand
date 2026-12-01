package com.campus.backend;

import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第十阶段：钱包余额与钱包流水查询测试。
 *
 * <p>覆盖本人余额、本人流水、未登录 401、URL 伪造 userId 无效、
 * 普通用户调用管理员充值 403、四类真实流水类型与金额方向、
 * 分页与上限、同一时间按 id 稳定排序、空列表、未知类型。</p>
 *
 * <p>只连接 campus_second_hand_test（TestDatabaseGuardConfig 启动期校验），
 * 所有账号使用 S10_WALLET_ 前缀并在前后清理；不执行真实资金写业务。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class WalletQueryTest {

    private static final String PREFIX = "S10_WALLET_";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private long buyerId;
    private long otherId;

    private String buyerToken;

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

        buyerId = createUser(PREFIX + "buyer");
        otherId = createUser(PREFIX + "other");

        buyerToken = jwtUtil.generateToken(buyerId, PREFIX + "buyer");
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 用例 ====================

    @Test
    void shouldReturnOwnBalance() throws Exception {

        createWallet(buyerId, "123.45");

        mockMvc.perform(get("/wallet")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.balance").value(123.45));
    }

    @Test
    void shouldReturnOnlyOwnRecords() throws Exception {

        createWallet(buyerId, "100.00");
        createWallet(otherId, "999.00");

        insertRecord(buyerId, "50.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-S10A", "管理员充值", null);
        insertRecord(buyerId, "-20.00", "PAY",
                null, "订单支付：S10-ORDER", null);
        insertRecord(otherId, "888.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-S10B", "他人充值", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(2))
                .andExpect(jsonPath("$.data.list[?(@.description == '他人充值')]")
                        .isEmpty());
    }

    @Test
    void shouldReturn401WhenNoToken() throws Exception {

        mockMvc.perform(get("/wallet"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/wallet/records"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldIgnoreForgedUserIdForBalance() throws Exception {

        createWallet(buyerId, "12.00");
        createWallet(otherId, "7777.00");

        mockMvc.perform(get("/wallet")
                        .param("userId", String.valueOf(otherId))
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(12.00));
    }

    @Test
    void shouldIgnoreForgedUserIdForRecords() throws Exception {

        createWallet(buyerId, "10.00");
        createWallet(otherId, "20.00");

        insertRecord(buyerId, "10.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-S10C", "本人充值", null);
        insertRecord(otherId, "20.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-S10D", "他人充值", null);

        mockMvc.perform(get("/wallet/records")
                        .param("userId", String.valueOf(otherId))
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].description").value("本人充值"));
    }

    @Test
    void shouldReturn403WhenNormalUserCallsAdminRecharge() throws Exception {

        createWallet(buyerId, "30.00");

        mockMvc.perform(post("/admin/wallet/recharge")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetUserId\":" + buyerId
                                + ",\"amount\":10.00,"
                                + "\"requestNo\":\"REQ-S10-0001\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("没有管理员权限"));

        assertEquals(0, new BigDecimal("30.00").compareTo(balanceOf(buyerId)));
        assertEquals(0, recordCount(buyerId));
    }

    @Test
    void shouldDisplayAdminRechargeRecord() throws Exception {

        createWallet(buyerId, "150.00");
        insertRecord(buyerId, "150.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-REQ-S10-0001",
                "管理员充值：管理员ID 1，管理员用户名 admin", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].recordType").value("ADMIN_RECHARGE"))
                .andExpect(jsonPath("$.data.list[0].amount").value(150.00))
                .andExpect(jsonPath("$.data.list[0].businessNo")
                        .value("ADMIN-RECHARGE-REQ-S10-0001"));
    }

    @Test
    void shouldDisplayPaymentRecordAsNegative() throws Exception {

        createWallet(buyerId, "80.00");
        insertRecord(buyerId, "-20.00", "PAY", null,
                "订单支付：S10-20261125", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].recordType").value("PAY"))
                .andExpect(jsonPath("$.data.list[0].amount").value(-20.00));
    }

    @Test
    void shouldDisplayReturnRefundAsPositive() throws Exception {

        createWallet(buyerId, "60.00");
        insertRecord(buyerId, "20.00", "RETURN_REFUND",
                "RETURN-REFUND-9001", "退货退款：订单明细 1", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].recordType").value("RETURN_REFUND"))
                .andExpect(jsonPath("$.data.list[0].amount").value(20.00));
    }

    @Test
    void shouldDisplayMerchantIncomeAsPositive() throws Exception {

        createWallet(buyerId, "200.00");
        insertRecord(buyerId, "100.00", "MERCHANT_INCOME",
                "MERCHANT-SETTLE-1001", "商家订单结算收入", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].recordType").value("MERCHANT_INCOME"))
                .andExpect(jsonPath("$.data.list[0].amount").value(100.00));
    }

    @Test
    void shouldPageRecordsAndRejectOversizedSize() throws Exception {

        createWallet(buyerId, "0.00");

        for (int i = 1; i <= 12; i++) {
            insertRecord(buyerId, String.valueOf(i) + ".00", "ADMIN_RECHARGE",
                    "ADMIN-RECHARGE-PAGE-" + i,
                    "分页流水 " + i,
                    null,
                    LocalDateTime.of(2026, 11, 1, 10, 0).plusMinutes(i));
        }

        mockMvc.perform(get("/wallet/records")
                        .param("page", "1")
                        .param("size", "10")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(10));

        mockMvc.perform(get("/wallet/records")
                        .param("page", "2")
                        .param("size", "10")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list.length()").value(2));

        mockMvc.perform(get("/wallet/records")
                        .param("page", "1")
                        .param("size", "51")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldSortSameCreatedAtByIdDesc() throws Exception {

        createWallet(buyerId, "0.00");

        LocalDateTime sameTime = LocalDateTime.of(2026, 11, 2, 9, 0);

        insertRecord(buyerId, "1.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-SAME-1", "同时间流水1", null, sameTime);
        insertRecord(buyerId, "2.00", "ADMIN_RECHARGE",
                "ADMIN-RECHARGE-SAME-2", "同时间流水2", null, sameTime);

        MvcResult result = mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andReturn();

        List<Integer> ids = JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.list[*].id"
        );

        assertEquals(2, ids.size());
        assertTrue(ids.get(0) > ids.get(1), "同一时间必须按 id 倒序");
    }

    @Test
    void shouldReturnEmptyRecordList() throws Exception {

        createWallet(buyerId, "0.00");

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0));
    }

    @Test
    void shouldReturnUnknownRecordTypeSafely() throws Exception {

        createWallet(buyerId, "5.00");
        insertRecord(buyerId, "-5.00", "LEGACY_X", null,
                "历史未知类型流水", null);

        mockMvc.perform(get("/wallet/records")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].recordType").value("LEGACY_X"))
                .andExpect(jsonPath("$.data.list[0].amount").value(-5.00));
    }

    // ==================== 辅助 ====================

    private long createUser(String username) {

        jdbc.update(
                "INSERT INTO sys_user(username, password, real_name, role, status) "
                        + "VALUES (?, ?, ?, ?, ?)",
                username,
                "test-password",
                "S10 钱包测试用户",
                "USER",
                "ACTIVE"
        );

        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void createWallet(long userId, String balance) {

        jdbc.update(
                "INSERT INTO wallet(user_id, balance) VALUES (?, ?)",
                userId,
                new BigDecimal(balance)
        );
    }

    private void insertRecord(
            long userId,
            String amount,
            String recordType,
            String businessNo,
            String description,
            Long orderId) {

        insertRecord(userId, amount, recordType, businessNo, description,
                orderId, LocalDateTime.now());
    }

    private void insertRecord(
            long userId,
            String amount,
            String recordType,
            String businessNo,
            String description,
            Long orderId,
            LocalDateTime createdAt) {

        jdbc.update(
                "INSERT INTO wallet_record(user_id, order_id, amount, record_type, "
                        + "business_no, description, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                userId,
                orderId,
                new BigDecimal(amount),
                recordType,
                businessNo,
                description,
                Timestamp.valueOf(createdAt)
        );
    }

    private BigDecimal balanceOf(long userId) {

        List<BigDecimal> balances = jdbc.queryForList(
                "SELECT balance FROM wallet WHERE user_id = ?",
                BigDecimal.class,
                userId
        );

        return balances.isEmpty() ? BigDecimal.ZERO : balances.get(0);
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

            jdbc.update("DELETE FROM wallet_record WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM wallet WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }
    }
}
