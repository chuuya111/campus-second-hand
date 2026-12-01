package com.campus.backend;

import com.campus.backend.controller.AdminController;
import com.campus.backend.dto.AdminMerchantPageResponse;
import com.campus.backend.dto.AdminMerchantResponse;
import com.campus.backend.dto.MerchantApplyRequest;
import com.campus.backend.dto.MerchantLevelHistoryPageResponse;
import com.campus.backend.dto.MerchantLevelHistoryResponse;
import com.campus.backend.dto.MerchantLevelUpdateRequest;
import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.dto.ReturnRequestResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.service.MerchantService;
import com.campus.backend.service.ReturnService;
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

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A8 第一阶段：五级商家费率与管理员手动调级测试。
 *
 * <p>只连接 campus_second_hand_test，使用 TestDatabaseGuard 与
 * SELECT DATABASE() 双重隔离校验；数据使用 A8_ 前缀并在结束后按外键顺序清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class MerchantLevelTest {

    private static final String PREFIX = "A8_";
    private static final String AUTH_PREFIX = "Bearer ";

    private static final BigDecimal AMOUNT = new BigDecimal("100.00");
    private static final BigDecimal SNAPSHOT_FEE = new BigDecimal("0.10");
    private static final BigDecimal SNAPSHOT_SELLER = new BigDecimal("99.90");
    private static final BigDecimal PLATFORM_BASE = new BigDecimal("1000.00");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private MerchantService merchantService;

    @Autowired
    private ReturnService returnService;

    private MockMvc mockMvc;

    @Autowired
    private AdminController adminController;

    private long sequence;

    private long adminId;
    private long normalUserId;
    private long sellerUserId;
    private long buyerId;

    private long merchantId;

    private String adminToken;
    private String normalUserToken;
    private String sellerToken;
    private String buyerToken;

    private BigDecimal platformOriginal;

    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> merchantIds = new ArrayList<>();
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> merchantOrderIds = new ArrayList<>();
    private final List<Long> orderItemIds = new ArrayList<>();
    private final List<Path> uploadedFiles = new ArrayList<>();

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals(
                TestDatabaseGuard.REQUIRED_DATABASE,
                jdbc.queryForObject("SELECT DATABASE()", String.class)
        );

        System.out.println(
                "[A8] 测试数据库 = " + jdbc.queryForObject(
                        "SELECT DATABASE()", String.class)
                        + "，隔离检查通过"
        );

        ensureLevelHistoryTable();

        platformOriginal = jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class
        );
        jdbc.update("UPDATE platform_account SET balance = ? WHERE id = 1",
                PLATFORM_BASE);

        adminId = createUser("admin", "ADMIN");
        normalUserId = createUser("normal", "USER");
        sellerUserId = createUser("seller", "USER");
        buyerId = createUser("buyer", "USER");

        merchantId = createMerchant(sellerUserId, PREFIX + "shopA", 1,
                new BigDecimal("0.0010"));

        adminToken = AUTH_PREFIX + jwtUtil.generateToken(
                adminId, PREFIX + "admin");
        normalUserToken = AUTH_PREFIX + jwtUtil.generateToken(
                normalUserId, PREFIX + "normal");
        sellerToken = AUTH_PREFIX + jwtUtil.generateToken(
                sellerUserId, PREFIX + "seller");
        buyerToken = AUTH_PREFIX + jwtUtil.generateToken(
                buyerId, PREFIX + "buyer");

        mockMvc = MockMvcBuilders.standaloneSetup(adminController).build();
    }

    @AfterEach
    void tearDown() {

        try {
            cleanTestData();
        } finally {
            if (platformOriginal != null) {
                jdbc.update(
                        "UPDATE platform_account SET balance = ? WHERE id = 1",
                        platformOriginal
                );
            }

            for (Path path : uploadedFiles) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 上传测试文件清理失败不影响测试结论
                }
            }
            uploadedFiles.clear();
        }
    }

    // ==================== 1. 五级等级与费率映射 ====================

    @Test
    void shouldMapFiveLevelsToFixedFeeRates() {

        assertFeeRate(1, "0.0010");
        assertFeeRate(2, "0.0020");
        assertFeeRate(3, "0.0050");
        assertFeeRate(4, "0.0075");
        assertFeeRate(5, "0.0100");

        assertThrows(IllegalArgumentException.class,
                () -> MerchantService.feeRateForLevel(0));
        assertThrows(IllegalArgumentException.class,
                () -> MerchantService.feeRateForLevel(6));
        assertThrows(IllegalArgumentException.class,
                () -> MerchantService.feeRateForLevel(null));
    }

    // ==================== 2. 新商家默认 1 级 0.1% ====================

    @Test
    void shouldDefaultNewMerchantToLevelOneAndLowestRate() {

        long newUserId = createUser("apply", "USER");
        // 旧版入驻接口使用裸 token（不带 Bearer 前缀）
        String newUserToken = jwtUtil.generateToken(
                newUserId, PREFIX + "apply");

        MerchantApplyRequest request = new MerchantApplyRequest();
        request.setShopName(PREFIX + "新店铺");
        request.setShopDescription("默认等级测试");
        request.setRealName("测试申请人");
        request.setGender("男");
        request.setPhone("13800138000");
        request.setBankAccount("6222020000000000");
        request.setIdCardImage(createUploadedFile());
        request.setBusinessLicenseImage(createUploadedFile());

        Merchant created = merchantService.apply(newUserToken, request);
        merchantIds.add(created.getId());

        assertEquals(1, created.getLevel());
        assertEquals(0, new BigDecimal("0.0010")
                .compareTo(created.getFeeRate()));

        assertEquals(1, jdbc.queryForObject(
                "SELECT level FROM merchant WHERE id = ?",
                Integer.class, created.getId()));
        assertEquals(0, new BigDecimal("0.0010").compareTo(
                jdbc.queryForObject(
                        "SELECT fee_rate FROM merchant WHERE id = ?",
                        BigDecimal.class, created.getId())));
    }

    // ==================== 3. 管理员成功调整等级 ====================

    @Test
    void shouldAllowAdminToChangeLevel() {

        AdminMerchantResponse response = merchantService.changeLevel(
                adminToken, merchantId, levelRequest(3, "经营表现优秀，升级"));

        assertEquals(3, response.getLevel());
        assertEquals(0, new BigDecimal("0.0050")
                .compareTo(response.getFeeRate()));

        assertMerchantLevelAndFee(merchantId, 3, "0.0050");
        assertEquals(1, historyCount(merchantId));
    }

    // ==================== 4. 非管理员不能调级 ====================

    @Test
    void shouldRejectNonAdminLevelChange() {

        assertThrows(ForbiddenException.class,
                () -> merchantService.changeLevel(
                        sellerToken, merchantId, levelRequest(3, "越权调级")));
        assertThrows(ForbiddenException.class,
                () -> merchantService.changeLevel(
                        normalUserToken, merchantId, levelRequest(3, "越权调级")));

        assertMerchantLevelAndFee(merchantId, 1, "0.0010");
        assertEquals(0, historyCount(merchantId));
    }

    // ==================== 5. 等级范围错误被拒绝 ====================

    @Test
    void shouldRejectLevelOutOfRange() {

        assertThrows(IllegalArgumentException.class,
                () -> merchantService.changeLevel(
                        adminToken, merchantId, levelRequest(0, "非法等级")));
        assertThrows(IllegalArgumentException.class,
                () -> merchantService.changeLevel(
                        adminToken, merchantId, levelRequest(6, "非法等级")));

        MerchantLevelUpdateRequest nullLevel = new MerchantLevelUpdateRequest();
        nullLevel.setLevel(null);
        nullLevel.setReason("空等级");
        assertThrows(IllegalArgumentException.class,
                () -> merchantService.changeLevel(
                        adminToken, merchantId, nullLevel));

        assertMerchantLevelAndFee(merchantId, 1, "0.0010");
        assertEquals(0, historyCount(merchantId));
    }

    // ==================== 6. 前端传入费率不能绕过等级映射 ====================

    @Test
    void shouldIgnoreClientSuppliedFeeRate() throws Exception {

        String body = "{\"level\":2,\"feeRate\":0.9000,"
                + "\"reason\":\"尝试传入费率\"}";

        mockMvc.perform(put("/admin/merchants/{merchantId}/level", merchantId)
                        .header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.level").value(2))
                .andExpect(jsonPath("$.data.feeRate").value(0.0020));

        // 数据库按等级映射保存费率，前端传入的 0.9000 被忽略
        assertMerchantLevelAndFee(merchantId, 2, "0.0020");
    }

    // ==================== 7. 等级与费率始终一致 ====================

    @Test
    void shouldKeepLevelAndFeeRateConsistent() {

        int[] levels = {2, 3, 4, 5};
        String[] rates = {"0.0020", "0.0050", "0.0075", "0.0100"};

        for (int index = 0; index < levels.length; index++) {
            merchantService.changeLevel(
                    adminToken,
                    merchantId,
                    levelRequest(levels[index], "统一调整到 " + levels[index] + " 级")
            );

            assertMerchantLevelAndFee(merchantId, levels[index], rates[index]);
        }

        assertEquals(4, historyCount(merchantId));
    }

    // ==================== 8. 等级变更历史记录正确 ====================

    @Test
    void shouldRecordLevelChangeHistory() {

        merchantService.changeLevel(
                adminToken, merchantId, levelRequest(4, "销量达标，升级到4级"));

        MerchantLevelHistoryPageResponse page = merchantService.getLevelHistory(
                adminToken, merchantId, 1, 10);

        assertEquals(1, page.getTotal());
        assertEquals(1, page.getList().size());

        MerchantLevelHistoryResponse history = page.getList().get(0);

        assertEquals(merchantId, history.getMerchantId());
        assertEquals(1, history.getOldLevel());
        assertEquals(4, history.getNewLevel());
        assertEquals(0, new BigDecimal("0.0010")
                .compareTo(history.getOldFeeRate()));
        assertEquals(0, new BigDecimal("0.0075")
                .compareTo(history.getNewFeeRate()));
        assertEquals(adminId, history.getOperatorId());
        assertEquals(
                jdbc.queryForObject(
                        "SELECT username FROM sys_user WHERE id = ?",
                        String.class, adminId),
                history.getOperatorName());
        assertEquals("销量达标，升级到4级", history.getReason());
        assertNotNull(history.getCreatedAt());
    }

    // ==================== 9. 相同等级重复调整不产生历史 ====================

    @Test
    void shouldNotCreateHistoryWhenLevelUnchanged() {

        merchantService.changeLevel(
                adminToken, merchantId, levelRequest(2, "第一次升级"));
        assertEquals(1, historyCount(merchantId));

        AdminMerchantResponse again = merchantService.changeLevel(
                adminToken, merchantId, levelRequest(2, "重复调整到2级"));

        assertEquals(2, again.getLevel());
        assertEquals(0, new BigDecimal("0.0020")
                .compareTo(again.getFeeRate()));
        assertEquals(1, historyCount(merchantId), "等级未变化不得产生多余历史");
    }

    // ==================== 10. 历史结算快照不受等级调整影响 ====================

    @Test
    void shouldNotModifySettlementSnapshotOnLevelChange() {

        long[] ids = createSettledOrder();

        merchantService.changeLevel(
                adminToken, merchantId, levelRequest(5, "升级到最高等级"));

        assertMerchantLevelAndFee(merchantId, 5, "0.0100");

        assertEquals(0, new BigDecimal("0.0010").compareTo(
                jdbc.queryForObject(
                        "SELECT fee_rate FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, ids[2])));
        assertEquals(0, SNAPSHOT_FEE.compareTo(
                jdbc.queryForObject(
                        "SELECT fee_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, ids[2])));
        assertEquals(0, SNAPSHOT_SELLER.compareTo(
                jdbc.queryForObject(
                        "SELECT seller_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, ids[2])));
    }

    // ==================== 11. A5 退款仍使用原结算快照 ====================

    @Test
    void shouldRefundUsingOriginalSettlementSnapshotAfterLevelChange() {

        long[] ids = createSettledOrder();
        long orderId = ids[0];
        long orderItemId = ids[2];

        // 先调级到 5 级（新费率 1%），再执行 A5 退货退款
        merchantService.changeLevel(
                adminToken, merchantId, levelRequest(5, "退款前升级"));

        ReturnApplyRequest apply = new ReturnApplyRequest();
        apply.setOrderItemId(orderItemId);
        apply.setReason("A8 历史快照退款验证");

        ReturnRequestResponse applied = returnService.apply(buyerToken, apply);

        ReturnAuditRequest audit = new ReturnAuditRequest();
        audit.setDecision("APPROVED");
        audit.setRemark("同意退货");

        ReturnRequestResponse audited = returnService.audit(
                sellerToken, applied.getId(), audit);

        assertEquals("APPROVED", audited.getStatus());

        // 退款按原结算快照：买家退款 100.00，商家扣回 99.90，平台收回 99.90
        assertEquals(0, AMOUNT.compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, new BigDecimal("999.90").compareTo(platformBalance()));

        // 结算快照保持原值，未被 5 级费率覆盖
        assertEquals(0, new BigDecimal("0.0010").compareTo(
                jdbc.queryForObject(
                        "SELECT fee_rate FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));
        assertEquals(0, SNAPSHOT_FEE.compareTo(
                jdbc.queryForObject(
                        "SELECT fee_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));
        assertEquals(0, SNAPSHOT_SELLER.compareTo(
                jdbc.queryForObject(
                        "SELECT seller_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));

        List<java.util.Map<String, Object>> flows = jdbc.queryForList(
                "SELECT record_type, amount FROM platform_flow "
                        + "WHERE order_id = ? AND record_type IN "
                        + "('RETURN_REFUND','RETURN_CLAWBACK') ORDER BY id",
                orderId);

        assertEquals(2, flows.size());
        assertEquals("RETURN_CLAWBACK", flows.get(0).get("record_type"));
        assertEquals(0, SNAPSHOT_SELLER.compareTo(
                (BigDecimal) flows.get(0).get("amount")));
        assertEquals("RETURN_REFUND", flows.get(1).get("record_type"));
        assertEquals(0, AMOUNT.negate().compareTo(
                (BigDecimal) flows.get(1).get("amount")));
    }

    // ==================== 管理员列表筛选 ====================

    @Test
    void shouldListMerchantsWithFilters() {

        long otherUserId = createUser("other", "USER");
        createMerchant(otherUserId, PREFIX + "shopB", 3,
                new BigDecimal("0.0050"));

        AdminMerchantPageResponse page = merchantService.listMerchants(
                adminToken, PREFIX + "shop", 3, "APPROVED", 1, 10);

        assertFalse(page.getList().isEmpty());
        assertEquals(page.getTotal(), page.getList().size());

        for (AdminMerchantResponse item : page.getList()) {
            assertEquals(3, item.getLevel());
            assertEquals("APPROVED", item.getAuditStatus());
            assertTrue(item.getShopName().startsWith(PREFIX));
            assertEquals(0, new BigDecimal("0.0050")
                    .compareTo(item.getFeeRate()));
        }

        AdminMerchantPageResponse pending = merchantService.listMerchants(
                adminToken, PREFIX + "shop", null, "PENDING", 1, 10);

        assertEquals(0, pending.getTotal());
    }

    // ==================== 测试辅助 ====================

    private MerchantLevelUpdateRequest levelRequest(int level, String reason) {

        MerchantLevelUpdateRequest request = new MerchantLevelUpdateRequest();
        request.setLevel(level);
        request.setReason(reason);

        return request;
    }

    private void assertFeeRate(int level, String expected) {

        assertEquals(0, new BigDecimal(expected)
                        .compareTo(MerchantService.feeRateForLevel(level)),
                level + "级费率应为 " + expected);
    }

    private void assertMerchantLevelAndFee(
            long merchantIdValue, int level, String feeRate) {

        Integer actualLevel = jdbc.queryForObject(
                "SELECT level FROM merchant WHERE id = ?",
                Integer.class, merchantIdValue);
        BigDecimal actualFee = jdbc.queryForObject(
                "SELECT fee_rate FROM merchant WHERE id = ?",
                BigDecimal.class, merchantIdValue);

        assertEquals(level, actualLevel);
        assertEquals(0, new BigDecimal(feeRate).compareTo(actualFee));
    }

    private int historyCount(long merchantIdValue) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM merchant_level_history "
                        + "WHERE merchant_id = ?",
                Integer.class, merchantIdValue);
    }

    private void ensureLevelHistoryTable() {

        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS `merchant_level_history` ("
                        + "`id` bigint NOT NULL AUTO_INCREMENT,"
                        + "`merchant_id` bigint NOT NULL,"
                        + "`old_level` tinyint NOT NULL,"
                        + "`new_level` tinyint NOT NULL,"
                        + "`old_fee_rate` decimal(5,4) NOT NULL,"
                        + "`new_fee_rate` decimal(5,4) NOT NULL,"
                        + "`operator_id` bigint DEFAULT NULL,"
                        + "`change_type` varchar(20) NOT NULL DEFAULT 'MANUAL',"
                        + "`evaluation_period` char(7) DEFAULT NULL,"
                        + "`reason` varchar(255) NOT NULL,"
                        + "`created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                        + "PRIMARY KEY (`id`),"
                        + "KEY `idx_merchant_level_history_merchant` "
                        + "(`merchant_id`, `created_at`),"
                        + "KEY `idx_merchant_level_history_operator` (`operator_id`),"
                        + "CONSTRAINT `fk_merchant_level_history_merchant` "
                        + "FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),"
                        + "CONSTRAINT `fk_merchant_level_history_operator` "
                        + "FOREIGN KEY (`operator_id`) REFERENCES `sys_user` (`id`)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 "
                        + "COLLATE=utf8mb4_0900_ai_ci"
        );

        // 兼容第一阶段已创建的旧表：补齐第二阶段新增列
        ensureColumn("merchant_level_history", "change_type",
                "ALTER TABLE merchant_level_history "
                        + "ADD COLUMN change_type varchar(20) NOT NULL "
                        + "DEFAULT 'MANUAL'");
        ensureColumn("merchant_level_history", "evaluation_period",
                "ALTER TABLE merchant_level_history "
                        + "ADD COLUMN evaluation_period char(7) DEFAULT NULL");
    }

    private void ensureColumn(String table, String column, String ddl) {

        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() "
                        + "AND table_name = ? AND column_name = ?",
                Integer.class, table, column);

        if (count != null && count == 0) {
            jdbc.execute(ddl);
        }
    }

    private String createUploadedFile() {

        String fileName = PREFIX + "upload_" + (++sequence)
                + "_" + System.nanoTime() + ".png";

        Path uploadRoot = Paths.get("uploads").toAbsolutePath().normalize();

        try {
            Files.createDirectories(uploadRoot);
            Path file = uploadRoot.resolve(fileName);
            Files.write(file, new byte[]{1, 2, 3});
            uploadedFiles.add(file);
        } catch (IOException e) {
            throw new IllegalStateException("测试上传文件创建失败", e);
        }

        return "/uploads/" + fileName;
    }

    private long createUser(String suffix, String role) {

        String username = PREFIX + suffix + "_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO sys_user(username, password, real_name, role, "
                        + "status, created_at, updated_at) "
                        + "VALUES (?, 'x', ?, ?, 'ACTIVE', NOW(), NOW())",
                username, username, role
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?",
                Long.class, username
        );

        userIds.add(id);
        return id;
    }

    private long createMerchant(
            long userId, String shopName, int level, BigDecimal feeRate) {

        jdbc.update(
                "INSERT INTO merchant(user_id, shop_name, level, fee_rate, "
                        + "audit_status, created_at) "
                        + "VALUES (?, ?, ?, ?, 'APPROVED', NOW())",
                userId, shopName, level, feeRate
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM merchant WHERE user_id = ?",
                Long.class, userId
        );

        merchantIds.add(id);
        return id;
    }

    /**
     * 构造一条已完成并已结算的订单：订单/子订单/明细/结算快照 + 钱包。
     *
     * @return {orderId, merchantOrderId, orderItemId}
     */
    private long[] createSettledOrder() {

        jdbc.update(
                "INSERT INTO wallet(user_id, balance) VALUES (?, ?)",
                buyerId, BigDecimal.ZERO);
        jdbc.update(
                "INSERT INTO wallet(user_id, balance) VALUES (?, ?)",
                sellerUserId, SNAPSHOT_SELLER);

        LocalDateTime completedAt = LocalDateTime.now().minusHours(1);

        jdbc.update(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "created_at, paid_at, completed_at) "
                        + "VALUES (?, ?, ?, 'COMPLETED', ?, ?, ?)",
                PREFIX + "ORDER_" + System.nanoTime(),
                buyerId,
                AMOUNT,
                completedAt,
                completedAt,
                completedAt
        );

        long orderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        orderIds.add(orderId);

        jdbc.update(
                "INSERT INTO merchant_order(order_id, merchant_id, sub_order_no, "
                        + "total_amount, status, created_at, completed_at) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', NOW(), ?)",
                orderId,
                merchantId,
                PREFIX + "SUB_" + System.nanoTime(),
                AMOUNT,
                completedAt
        );

        long merchantOrderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        merchantOrderIds.add(merchantOrderId);

        jdbc.update(
                "INSERT INTO product(merchant_id, name, price, stock, status, "
                        + "created_at, updated_at, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', NOW(), NOW(), 0)",
                merchantId,
                PREFIX + "商品_" + System.nanoTime(),
                AMOUNT
        );

        long productId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        productIds.add(productId);

        jdbc.update(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount, created_at) "
                        + "VALUES (?, ?, ?, ?, 1, ?, NOW())",
                merchantOrderId,
                productId,
                PREFIX + "退货测试商品",
                AMOUNT,
                AMOUNT
        );

        long orderItemId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        orderItemIds.add(orderItemId);

        jdbc.update(
                "INSERT INTO settlement_record(order_item_id, merchant_id, "
                        + "total_amount, fee_rate, fee_amount, seller_amount, "
                        + "status, settled_at, created_at) "
                        + "VALUES (?, ?, ?, 0.0010, ?, ?, 'SETTLED', NOW(), NOW())",
                orderItemId,
                merchantId,
                AMOUNT,
                SNAPSHOT_FEE,
                SNAPSHOT_SELLER
        );

        return new long[]{orderId, merchantOrderId, orderItemId};
    }

    private BigDecimal balanceOf(long userId) {

        return jdbc.queryForObject(
                "SELECT balance FROM wallet WHERE user_id = ?",
                BigDecimal.class,
                userId
        );
    }

    private BigDecimal platformBalance() {

        return jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class
        );
    }

    private void cleanTestData() {

        for (Long merchantIdValue : merchantIds) {
            jdbc.update(
                    "DELETE FROM merchant_level_history WHERE merchant_id = ?",
                    merchantIdValue);
        }

        for (Long orderItemId : orderItemIds) {
            jdbc.update("DELETE FROM return_request WHERE order_item_id = ?",
                    orderItemId);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM wallet_record WHERE user_id = ?", userId);
        }

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM platform_flow WHERE order_id = ?", orderId);
        }

        for (Long orderItemId : orderItemIds) {
            jdbc.update("DELETE FROM settlement_record WHERE order_item_id = ?",
                    orderItemId);
            jdbc.update("DELETE FROM order_item WHERE id = ?", orderItemId);
        }

        for (Long merchantOrderId : merchantOrderIds) {
            jdbc.update("DELETE FROM merchant_order WHERE id = ?",
                    merchantOrderId);
        }

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM orders WHERE id = ?", orderId);
        }

        for (Long productId : productIds) {
            jdbc.update("DELETE FROM product WHERE id = ?", productId);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM wallet WHERE user_id = ?", userId);
        }

        for (Long merchantIdValue : merchantIds) {
            jdbc.update("DELETE FROM merchant WHERE id = ?", merchantIdValue);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }

        userIds.clear();
        merchantIds.clear();
        productIds.clear();
        orderIds.clear();
        merchantOrderIds.clear();
        orderItemIds.clear();
    }
}
