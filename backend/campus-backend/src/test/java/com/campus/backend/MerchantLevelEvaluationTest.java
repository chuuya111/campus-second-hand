package com.campus.backend;

import com.campus.backend.dto.AdminMerchantEvaluationResponse;
import com.campus.backend.dto.EvaluationOutcome;
import com.campus.backend.dto.MerchantEvaluationStats;
import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.dto.ReturnRequestResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.service.MerchantLevelEvaluationService;
import com.campus.backend.service.ReturnService;
import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.task.MerchantLevelEvaluationScheduler;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A8 第二阶段：商家动态等级评估与自动调级测试。
 *
 * <p>仅连接 campus_second_hand_test，保留 TestDatabaseGuard 与
 * SELECT DATABASE() 双重隔离检查；测试数据使用 A8E_ 前缀并清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class MerchantLevelEvaluationTest {

    private static final String PREFIX = "A8E_";
    private static final LocalDateTime NOW =
            LocalDateTime.of(2026, 11, 25, 10, 0);

    private static final String PERIOD = "2026-11";
    private static final String PERIOD_PREV = "2026-10";
    private static final String PERIOD_FIRST = "2026-09";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private MerchantLevelEvaluationService evaluationService;

    @Autowired
    private ReturnService returnService;

    private long sequence;

    private long adminId;
    private long buyerId;
    private long sellerUserId;

    private String adminToken;
    private String buyerToken;
    private String sellerToken;

    private BigDecimal platformOriginal;

    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> merchantIds = new ArrayList<>();
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> merchantOrderIds = new ArrayList<>();
    private final List<Long> orderItemIds = new ArrayList<>();

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals(
                TestDatabaseGuard.REQUIRED_DATABASE,
                jdbc.queryForObject("SELECT DATABASE()", String.class)
        );

        System.out.println(
                "[A8-2] 测试数据库 = " + jdbc.queryForObject(
                        "SELECT DATABASE()", String.class)
                        + "，隔离检查通过"
        );

        ensureEvaluationSchema();

        platformOriginal = jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class);
        jdbc.update("UPDATE platform_account SET balance = ? WHERE id = 1",
                new BigDecimal("1000.00"));

        adminId = createUser("admin", "ADMIN");
        buyerId = createUser("buyer", "USER");
        sellerUserId = createUser("seller", "USER");

        adminToken = "Bearer " + jwtUtil.generateToken(adminId, PREFIX + "admin");
        buyerToken = "Bearer " + jwtUtil.generateToken(buyerId, PREFIX + "buyer");
        sellerToken = "Bearer " + jwtUtil.generateToken(
                sellerUserId, PREFIX + "seller");
    }

    @AfterEach
    void tearDown() {

        try {
            cleanTestData();
        } finally {
            if (platformOriginal != null) {
                jdbc.update(
                        "UPDATE platform_account SET balance = ? WHERE id = 1",
                        platformOriginal);
            }
        }
    }

    // ==================== 1. 五级升级门槛 ====================

    @Test
    void shouldApplyAllFiveUpgradeThresholds() {

        assertEquals(2, MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(10, "90.00", "1000.00", 5)));

        assertEquals(3, MerchantLevelEvaluationService.eligibleUpgradeTarget(
                2, stats(10, "93.00", "5000.00", 20)));

        assertEquals(4, MerchantLevelEvaluationService.eligibleUpgradeTarget(
                3, stats(10, "95.00", "15000.00", 50)));

        assertEquals(5, MerchantLevelEvaluationService.eligibleUpgradeTarget(
                4, stats(10, "97.00", "30000.00", 100)));

        // 任一项差 0.01 / 1 单都不满足
        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                2, stats(10, "92.99", "5000.00", 20)));
        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                2, stats(10, "93.00", "4999.99", 20)));
        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                2, stats(10, "93.00", "5000.00", 19)));
    }

    // ==================== 2. 满意度不足 ====================

    @Test
    void shouldRejectUpgradeWhenSatisfactionInsufficient() {

        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(20, "89.99", "5000.00", 20)));
    }

    // ==================== 3. 交易额不足 ====================

    @Test
    void shouldRejectUpgradeWhenAmountInsufficient() {

        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(20, "99.00", "999.99", 20)));
    }

    // ==================== 4. 完成订单数不足 ====================

    @Test
    void shouldRejectUpgradeWhenOrderCountInsufficient() {

        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(20, "99.00", "5000.00", 4)));
    }

    // ==================== 5. 有效评价少于 10 条 ====================

    @Test
    void shouldRejectUpgradeWhenValidReviewsLessThanTen() {

        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(9, "100.00", "30000.00", 100)));
    }

    // ==================== 6. 新商家 90 天保护期 ====================

    @Test
    void shouldSkipNewMerchantWithinNinetyDays() {

        long merchantId = createMerchant(1, NOW.minusDays(30));
        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrder(merchantId, new BigDecimal("2000.00"),
                NOW.minusDays(5), false);

        EvaluationOutcome outcome = evaluationService.evaluateMerchant(
                merchantId, PERIOD, NOW);

        assertEquals(EvaluationOutcome.SKIP_PROTECTED, outcome);
        assertLevelAndFee(merchantId, 1, "0.0010");
        assertEquals("PROTECTED", evaluationAction(merchantId, PERIOD));
    }

    // ==================== 7. 管理员手动调级 90 天保护期 ====================

    @Test
    void shouldSkipAfterManualChangeWithinNinetyDays() {

        long merchantId = createMerchant(2, NOW.minusDays(365));
        jdbc.update(
                "INSERT INTO merchant_level_history(merchant_id, old_level, "
                        + "new_level, old_fee_rate, new_fee_rate, operator_id, "
                        + "change_type, reason, created_at) "
                        + "VALUES (?, 1, 2, 0.0010, 0.0020, ?, 'MANUAL', "
                        + "'管理员手动调级', ?)",
                merchantId, adminId, NOW.minusDays(30));

        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrder(merchantId, new BigDecimal("30000.00"),
                NOW.minusDays(5), false);

        EvaluationOutcome outcome = evaluationService.evaluateMerchant(
                merchantId, PERIOD, NOW);

        assertEquals(EvaluationOutcome.SKIP_PROTECTED, outcome);
        assertLevelAndFee(merchantId, 2, "0.0020");
    }

    // ==================== 8. 连续两次风险才降级 ====================

    @Test
    void shouldDowngradeOnlyAfterTwoConsecutiveRisks() {

        long merchantId = createMerchant(3, NOW.minusDays(365));
        addSettledOrder(merchantId, new BigDecimal("1000.00"),
                NOW.minusDays(10), false);

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(merchantId, PERIOD_PREV, NOW));
        assertEquals(3, levelOf(merchantId));
        assertEquals(1, riskStreak(merchantId, PERIOD_PREV));

        assertEquals(EvaluationOutcome.DOWNGRADE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));

        assertLevelAndFee(merchantId, 2, "0.0020");
        assertEquals(0, riskStreak(merchantId, PERIOD), "降级后连续计数归零");
        assertEquals(1, autoHistoryCount(merchantId));
    }

    // ==================== 9. 中间一次风险消失后计数重置 ====================

    @Test
    void shouldResetRiskStreakWhenRiskDisappears() {

        long merchantId = createMerchant(3, NOW.minusDays(365));
        long[] lowChain = addSettledOrder(merchantId,
                new BigDecimal("1000.00"), NOW.minusDays(10), false);

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(
                        merchantId, PERIOD_FIRST, NOW));

        // 第二个月交易额提升，风险消失
        long[] highChain = addSettledOrder(merchantId,
                new BigDecimal("10000.00"), NOW.minusDays(8), false);

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(merchantId, PERIOD_PREV, NOW));
        assertEquals(0, riskStreak(merchantId, PERIOD_PREV));

        // 第三个月再次低交易额，仅连续 1 次，不降级
        deleteSettlementChain(highChain);

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));
        assertEquals(1, riskStreak(merchantId, PERIOD));
        assertEquals(3, levelOf(merchantId));
        assertTrue(lowChain[2] > 0);
    }

    // ==================== 10. 交易额低于 60% 门槛 ====================

    @Test
    void shouldDetectAmountRiskBelowSixtyPercent() {

        assertTrue(MerchantLevelEvaluationService.hasDowngradeRisk(
                2, stats(0, null, "599.99", 0)));
        assertFalse(MerchantLevelEvaluationService.hasDowngradeRisk(
                2, stats(0, null, "600.00", 0)));

        // 4 级门槛 15000 × 60% = 9000
        assertTrue(MerchantLevelEvaluationService.hasDowngradeRisk(
                4, stats(0, null, "8999.99", 0)));
        assertFalse(MerchantLevelEvaluationService.hasDowngradeRisk(
                4, stats(0, null, "9000.00", 0)));
    }

    // ==================== 11. 满意度低于 80% ====================

    @Test
    void shouldDetectSatisfactionRiskBelowEightyPercent() {

        assertTrue(MerchantLevelEvaluationService.hasDowngradeRisk(
                2, stats(10, "79.99", "30000.00", 100)));
        assertFalse(MerchantLevelEvaluationService.hasDowngradeRisk(
                2, stats(10, "80.00", "30000.00", 100)));

        // 有效评价少于10条时，不按满意度触发降级
        assertFalse(MerchantLevelEvaluationService.hasDowngradeRisk(
                2, stats(9, "10.00", "30000.00", 100)));
    }

    // ==================== 12. 1级、5级边界 ====================

    @Test
    void shouldRespectLevelOneAndFiveBoundaries() {

        // 5 级不能继续升级
        assertNull(MerchantLevelEvaluationService.eligibleUpgradeTarget(
                5, stats(100, "100.00", "300000.00", 1000)));

        long levelFiveId = createMerchant(5, NOW.minusDays(365));
        addReviews(levelFiveId, 20, 5, NOW.minusDays(10));
        addSettledOrder(levelFiveId, new BigDecimal("30000.00"),
                NOW.minusDays(5), false);

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(levelFiveId, PERIOD, NOW));
        assertLevelAndFee(levelFiveId, 5, "0.0100");

        // 1 级即使连续风险也不能降级
        long levelOneId = createMerchant(1, NOW.minusDays(365));
        addReviews(levelOneId, 10, 1, NOW.minusDays(10));

        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(
                        levelOneId, PERIOD_PREV, NOW));
        assertEquals(EvaluationOutcome.NONE,
                evaluationService.evaluateMerchant(levelOneId, PERIOD, NOW));
        assertLevelAndFee(levelOneId, 1, "0.0010");
    }

    // ==================== 13. 每次最多升降一级 ====================

    @Test
    void shouldChangeAtMostOneLevelPerEvaluation() {

        // 1 级即使达到 5 级门槛，也只能升到 2 级
        assertEquals(2, MerchantLevelEvaluationService.eligibleUpgradeTarget(
                1, stats(100, "100.00", "30000.00", 500)));

        long merchantId = createMerchant(1, NOW.minusDays(365));
        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrders(merchantId, 5, new BigDecimal("1000.00"),
                NOW.minusDays(10));

        assertEquals(EvaluationOutcome.UPGRADE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));
        assertLevelAndFee(merchantId, 2, "0.0020");
    }

    // ==================== 14. 重复执行同一周期幂等 ====================

    @Test
    void shouldNotProcessSamePeriodTwice() {

        long merchantId = createMerchant(1, NOW.minusDays(365));
        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrders(merchantId, 5, new BigDecimal("400.00"),
                NOW.minusDays(5));

        assertEquals(EvaluationOutcome.UPGRADE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));
        assertEquals(EvaluationOutcome.ALREADY_PROCESSED,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));

        assertEquals(1, evaluationCount(merchantId, PERIOD));
        assertEquals(1, autoHistoryCount(merchantId));
        assertLevelAndFee(merchantId, 2, "0.0020");
    }

    // ==================== 15. 单个商家失败不影响其他商家 ====================

    @Test
    void shouldIsolateSingleMerchantFailureInScheduler() {

        MerchantMapper mapper = mock(MerchantMapper.class);
        MerchantLevelEvaluationService service =
                mock(MerchantLevelEvaluationService.class);

        when(mapper.selectApprovedMerchantIds(0L, 200))
                .thenReturn(List.of(1L, 2L));
        when(service.evaluateMerchant(eq(1L), eq(PERIOD), eq(NOW)))
                .thenThrow(new IllegalStateException("模拟单个商家失败"));
        when(service.evaluateMerchant(eq(2L), eq(PERIOD), eq(NOW)))
                .thenReturn(EvaluationOutcome.UPGRADE);

        MerchantLevelEvaluationScheduler scheduler =
                new MerchantLevelEvaluationScheduler(mapper, service, 200, 5000);

        MerchantLevelEvaluationScheduler.EvaluationRunSummary summary =
                scheduler.runForPeriod(PERIOD, NOW);

        assertEquals(1, summary.getFailed());
        assertEquals(1, summary.getUpgraded());
        assertEquals(1, summary.getEvaluated());
    }

    // ==================== 16. 等级与费率保持一致 ====================

    @Test
    void shouldKeepLevelAndFeeRateConsistentAfterAutoChange() {

        long merchantId = createMerchant(1, NOW.minusDays(365));
        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrders(merchantId, 5, new BigDecimal("400.00"),
                NOW.minusDays(10));

        assertEquals(EvaluationOutcome.UPGRADE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));

        assertLevelAndFee(merchantId, 2, "0.0020");
    }

    // ==================== 17/18. 历史结算快照与 A5 退款兼容 ====================

    @Test
    void shouldKeepSettlementSnapshotAndRefundCompatibility() {

        long merchantId = createMerchant(1, NOW.minusDays(365));
        long sellerId = userIdOfMerchant(merchantId);
        String currentSellerToken = "Bearer " + jwtUtil.generateToken(
                sellerId, PREFIX + "seller_" + merchantId);

        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrders(merchantId, 5, new BigDecimal("400.00"),
                NOW.minusDays(5));

        // 精确快照：100 元，费率 0.0010，手续费 0.10，商家货款 99.90
        // 完成时间需在 24 小时内才能走 A5 退货
        long[] chain = addSettledOrderWithSnapshot(
                merchantId, new BigDecimal("100.00"),
                LocalDateTime.now().minusHours(1));

        // 自动升级触发等级/费率变化
        assertEquals(EvaluationOutcome.UPGRADE,
                evaluationService.evaluateMerchant(merchantId, PERIOD, NOW));
        assertLevelAndFee(merchantId, 2, "0.0020");

        assertSnapshot(chain[2]);

        // A5 退款仍按原结算快照冲正
        jdbc.update("INSERT INTO wallet(user_id, balance) VALUES (?, 0.00)",
                buyerId);
        jdbc.update("INSERT INTO wallet(user_id, balance) VALUES (?, 99.90)",
                sellerId);

        ReturnApplyRequest apply = new ReturnApplyRequest();
        apply.setOrderItemId(chain[2]);
        apply.setReason("A8-2 快照兼容验证");

        ReturnRequestResponse applied = returnService.apply(buyerToken, apply);

        ReturnAuditRequest audit = new ReturnAuditRequest();
        audit.setDecision("APPROVED");
        audit.setRemark("同意退货");

        assertEquals("APPROVED",
                returnService.audit(
                        currentSellerToken, applied.getId(), audit)
                        .getStatus());

        assertSnapshot(chain[2]);
        assertEquals(0, new BigDecimal("100.00").compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerId)));
        assertEquals(0, new BigDecimal("999.90").compareTo(platformBalance()));
    }

    // ==================== 19. 明细级部分退款：只扣对应明细 ====================

    @Test
    void shouldCountPartialRefundByOrderItemOnly() {

        // A 订单：商品 100 元 + 200 元，100 元商品退款成功，净交易额应为 200 元
        long merchantId = createMerchant(2, NOW.minusDays(365));

        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("100.00"), new BigDecimal("200.00")),
                Set.of(0),
                NOW.minusDays(3));

        MerchantEvaluationStats stats =
                evaluationService.computeStats(merchantId, NOW);

        assertEquals(0, new BigDecimal("200.00")
                .compareTo(stats.getSettledAmount()));
        assertEquals(1, stats.getCompletedOrderCount());
    }

    // ==================== 20. 全部退款：净交易额为 0 ====================

    @Test
    void shouldCountZeroAmountForFullyRefundedOrder() {

        // B 订单：商品 300 元，全部退款成功，净交易额应为 0 元
        long merchantId = createMerchant(2, NOW.minusDays(365));

        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("300.00")),
                Set.of(0),
                NOW.minusDays(3));

        MerchantEvaluationStats stats =
                evaluationService.computeStats(merchantId, NOW);

        assertEquals(0, BigDecimal.ZERO.compareTo(stats.getSettledAmount()));
        assertEquals(0, stats.getCompletedOrderCount());
    }

    // ==================== 21. 无退款：按明细全额累计 ====================

    @Test
    void shouldCountFullAmountWithoutRefund() {

        // C 订单：商品 100 元 + 200 元，无退款，净交易额应为 300 元
        long merchantId = createMerchant(2, NOW.minusDays(365));

        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("100.00"), new BigDecimal("200.00")),
                Set.of(),
                NOW.minusDays(3));

        MerchantEvaluationStats stats =
                evaluationService.computeStats(merchantId, NOW);

        assertEquals(0, new BigDecimal("300.00")
                .compareTo(stats.getSettledAmount()));
        assertEquals(1, stats.getCompletedOrderCount());
    }

    // ==================== 22. 退款对完成订单数的影响 ====================

    @Test
    void shouldCountCompletedOrdersByNetAmountAfterRefund() {

        long merchantId = createMerchant(2, NOW.minusDays(365));

        // 未退款订单：100 + 200 = 300，计 1 笔
        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("100.00"), new BigDecimal("200.00")),
                Set.of(),
                NOW.minusDays(3));

        // 全部退款订单：300，计 0 笔
        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("300.00")),
                Set.of(0),
                NOW.minusDays(3));

        // 部分退款订单：100 + 200，扣除 100 后仍有 200，计 1 笔
        addSettledOrderWithItems(
                merchantId,
                List.of(new BigDecimal("100.00"), new BigDecimal("200.00")),
                Set.of(0),
                NOW.minusDays(3));

        MerchantEvaluationStats stats =
                evaluationService.computeStats(merchantId, NOW);

        assertEquals(0, new BigDecimal("500.00")
                .compareTo(stats.getSettledAmount()));
        assertEquals(2, stats.getCompletedOrderCount());
    }

    // ==================== 管理员评估详情 ====================

    @Test
    void shouldReturnEvaluationSummaryForAdmin() {

        long merchantId = createMerchant(1, NOW.minusDays(365));
        addReviews(merchantId, 10, 5, NOW.minusDays(10));
        addSettledOrders(merchantId, 5, new BigDecimal("400.00"),
                NOW.minusDays(5));

        evaluationService.evaluateMerchant(merchantId, PERIOD, NOW);

        AdminMerchantEvaluationResponse response =
                evaluationService.getEvaluationSummary(adminToken, merchantId);

        assertEquals(merchantId, response.getMerchantId());
        assertEquals(2, response.getLevel());
        assertEquals(0, new BigDecimal("0.0020")
                .compareTo(response.getFeeRate()));
        assertEquals(10, response.getValidReviewCount());
        assertEquals(0, new BigDecimal("100.00")
                .compareTo(response.getSatisfactionRate()));
        assertEquals(0, new BigDecimal("2000.00")
                .compareTo(response.getSettledAmount()));
        assertEquals(5, response.getCompletedOrderCount());
        assertFalse(response.isProtectedNow());
        assertEquals("UPGRADE", response.getLastEvaluationAction());
        assertNotNull(response.getLastEvaluatedAt());
    }

    // ==================== 测试辅助 ====================

    private MerchantEvaluationStats stats(
            int validReviewCount,
            String satisfaction,
            String settledAmount,
            int completedOrderCount) {

        MerchantEvaluationStats stats = new MerchantEvaluationStats();
        stats.setValidReviewCount(validReviewCount);
        stats.setSatisfactionRate(
                satisfaction == null ? null : new BigDecimal(satisfaction));
        stats.setSettledAmount(new BigDecimal(settledAmount));
        stats.setCompletedOrderCount(completedOrderCount);

        return stats;
    }

    private long createUser(String suffix, String role) {

        String username = PREFIX + suffix + "_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO sys_user(username, password, real_name, role, "
                        + "status, created_at, updated_at) "
                        + "VALUES (?, 'x', ?, ?, 'ACTIVE', NOW(), NOW())",
                username, username, role);

        long id = jdbc.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?",
                Long.class, username);

        userIds.add(id);
        return id;
    }

    private long createMerchant(int level, LocalDateTime createdAt) {

        String feeRate = level == 1 ? "0.0010"
                : level == 2 ? "0.0020"
                : level == 3 ? "0.0050"
                : level == 4 ? "0.0075" : "0.0100";

        jdbc.update(
                "INSERT INTO merchant(user_id, shop_name, level, fee_rate, "
                        + "satisfaction_rate, audit_status, created_at) "
                        + "VALUES (?, ?, ?, ?, 0.00, 'APPROVED', ?)",
                sellerUserId,
                PREFIX + "shop_" + (++sequence) + "_" + System.nanoTime(),
                level,
                new BigDecimal(feeRate),
                createdAt);

        long id = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        merchantIds.add(id);

        // 每个商家需要独立用户，避免 merchant.user_id 唯一约束冲突
        sellerUserId = createUser("seller", "USER");

        return id;
    }

    private long userIdOfMerchant(long merchantId) {

        return jdbc.queryForObject(
                "SELECT user_id FROM merchant WHERE id = ?",
                Long.class, merchantId);
    }

    private void addReviews(
            long merchantId, int count, int rating, LocalDateTime time) {

        long userId = userIdOfMerchant(merchantId);

        for (int i = 0; i < count; i++) {
            long[] chain = createOrderChain(merchantId,
                    new BigDecimal("10.00"), time, false);
            jdbc.update(
                    "INSERT INTO review(order_item_id, reviewer_id, reviewee_id, "
                            + "review_type, rating, content, created_at) "
                            + "VALUES (?, ?, ?, 'BUYER_TO_SELLER', ?, '测试评价', ?)",
                    chain[2], buyerId, userId, rating, time);
        }
    }

    private void addSettledOrders(
            long merchantId,
            int count,
            BigDecimal amount,
            LocalDateTime settledAt) {

        for (int i = 0; i < count; i++) {
            addSettledOrder(merchantId, amount, settledAt, false);
        }
    }

    private long[] addSettledOrder(
            long merchantId,
            BigDecimal amount,
            LocalDateTime settledAt,
            boolean refunded) {
        long[] chain = createOrderChain(merchantId, amount, settledAt, refunded);

        jdbc.update(
                "INSERT INTO settlement_record(order_item_id, merchant_id, "
                        + "total_amount, fee_rate, fee_amount, seller_amount, "
                        + "status, settled_at, created_at) "
                        + "VALUES (?, ?, ?, 0.0010, 0.00, ?, 'SETTLED', ?, ?)",
                chain[2], merchantId, amount, amount, settledAt, settledAt);

        return chain;
    }

    /**
     * 创建一笔含多个商品明细的商家订单，并按明细写入结算记录。
     *
     * <p>refundedIndexes 指定需要成功退款的明细下标，用于验证明细级退款口径。
     * 返回 [orderId, merchantOrderId, orderItemId...]。</p>
     */
    private long[] addSettledOrderWithItems(
            long merchantId,
            List<BigDecimal> itemAmounts,
            Set<Integer> refundedIndexes,
            LocalDateTime settledAt) {

        BigDecimal total = itemAmounts.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        jdbc.update(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "created_at, paid_at, completed_at) "
                        + "VALUES (?, ?, ?, 'COMPLETED', ?, ?, ?)",
                PREFIX + "ORDER_" + (++sequence) + "_" + System.nanoTime(),
                buyerId, total, settledAt, settledAt, settledAt);

        long orderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        orderIds.add(orderId);

        jdbc.update(
                "INSERT INTO merchant_order(order_id, merchant_id, sub_order_no, "
                        + "total_amount, status, created_at, completed_at) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', ?, ?)",
                orderId, merchantId,
                PREFIX + "SUB_" + (++sequence) + "_" + System.nanoTime(),
                total, settledAt, settledAt);

        long merchantOrderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        merchantOrderIds.add(merchantOrderId);

        long[] chain = new long[2 + itemAmounts.size()];
        chain[0] = orderId;
        chain[1] = merchantOrderId;

        for (int i = 0; i < itemAmounts.size(); i++) {

            BigDecimal amount = itemAmounts.get(i);

            jdbc.update(
                    "INSERT INTO product(merchant_id, name, price, stock, status, "
                            + "created_at, updated_at, deleted) "
                            + "VALUES (?, ?, ?, 10, 'ON_SALE', NOW(), NOW(), 0)",
                    merchantId,
                    PREFIX + "商品_" + (++sequence) + "_" + System.nanoTime(),
                    amount);

            long productId = jdbc.queryForObject(
                    "SELECT LAST_INSERT_ID()", Long.class);
            productIds.add(productId);

            jdbc.update(
                    "INSERT INTO order_item(merchant_order_id, product_id, "
                            + "product_name, price, quantity, amount, created_at) "
                            + "VALUES (?, ?, ?, ?, 1, ?, ?)",
                    merchantOrderId, productId, PREFIX + "测试商品",
                    amount, amount, settledAt);

            long orderItemId = jdbc.queryForObject(
                    "SELECT LAST_INSERT_ID()", Long.class);
            orderItemIds.add(orderItemId);

            jdbc.update(
                    "INSERT INTO settlement_record(order_item_id, merchant_id, "
                            + "total_amount, fee_rate, fee_amount, seller_amount, "
                            + "status, settled_at, created_at) "
                            + "VALUES (?, ?, ?, 0.0010, 0.00, ?, 'SETTLED', ?, ?)",
                    orderItemId, merchantId, amount, amount, settledAt, settledAt);

            if (refundedIndexes.contains(i)) {
                jdbc.update(
                        "INSERT INTO return_request(order_item_id, user_id, reason, "
                                + "status, created_at, audit_time) "
                                + "VALUES (?, ?, '已退款', 'APPROVED', ?, ?)",
                        orderItemId, buyerId, settledAt, settledAt);
            }

            chain[2 + i] = orderItemId;
        }

        return chain;
    }

    private long[] addSettledOrderWithSnapshot(
            long merchantId, BigDecimal amount, LocalDateTime settledAt) {

        long[] chain = createOrderChain(merchantId, amount, settledAt, false);

        jdbc.update(
                "INSERT INTO settlement_record(order_item_id, merchant_id, "
                        + "total_amount, fee_rate, fee_amount, seller_amount, "
                        + "status, settled_at, created_at) "
                        + "VALUES (?, ?, ?, 0.0010, 0.10, 99.90, 'SETTLED', ?, ?)",
                chain[2], merchantId, amount, settledAt, settledAt);

        return chain;
    }

    private long[] createOrderChain(
            long merchantId,
            BigDecimal amount,
            LocalDateTime time,
            boolean refunded) {

        jdbc.update(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "created_at, paid_at, completed_at) "
                        + "VALUES (?, ?, ?, 'COMPLETED', ?, ?, ?)",
                PREFIX + "ORDER_" + (++sequence) + "_" + System.nanoTime(),
                buyerId, amount, time, time, time);

        long orderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        orderIds.add(orderId);

        jdbc.update(
                "INSERT INTO merchant_order(order_id, merchant_id, sub_order_no, "
                        + "total_amount, status, created_at, completed_at) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', ?, ?)",
                orderId, merchantId,
                PREFIX + "SUB_" + (++sequence) + "_" + System.nanoTime(),
                amount, time, time);

        long merchantOrderId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        merchantOrderIds.add(merchantOrderId);

        jdbc.update(
                "INSERT INTO product(merchant_id, name, price, stock, status, "
                        + "created_at, updated_at, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', NOW(), NOW(), 0)",
                merchantId,
                PREFIX + "商品_" + (++sequence) + "_" + System.nanoTime(),
                amount);

        long productId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        productIds.add(productId);

        jdbc.update(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount, created_at) "
                        + "VALUES (?, ?, ?, ?, 1, ?, ?)",
                merchantOrderId, productId, PREFIX + "测试商品",
                amount, amount, time);

        long orderItemId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class);
        orderItemIds.add(orderItemId);

        if (refunded) {
            jdbc.update(
                    "INSERT INTO return_request(order_item_id, user_id, reason, "
                            + "status, created_at, audit_time) "
                            + "VALUES (?, ?, '已退款', 'APPROVED', ?, ?)",
                    orderItemId, buyerId, time, time);
        }

        return new long[]{orderId, merchantOrderId, orderItemId};
    }

    private void deleteSettlementChain(long[] chain) {

        jdbc.update("DELETE FROM settlement_record WHERE order_item_id = ?",
                chain[2]);
        jdbc.update("DELETE FROM order_item WHERE id = ?", chain[2]);
        jdbc.update("DELETE FROM merchant_order WHERE id = ?", chain[1]);
        jdbc.update("DELETE FROM orders WHERE id = ?", chain[0]);
    }

    private void assertLevelAndFee(
            long merchantId, int level, String feeRate) {

        assertEquals(level, jdbc.queryForObject(
                "SELECT level FROM merchant WHERE id = ?",
                Integer.class, merchantId));
        assertEquals(0, new BigDecimal(feeRate).compareTo(
                jdbc.queryForObject(
                        "SELECT fee_rate FROM merchant WHERE id = ?",
                        BigDecimal.class, merchantId)));
    }

    private int levelOf(long merchantId) {

        return jdbc.queryForObject(
                "SELECT level FROM merchant WHERE id = ?",
                Integer.class, merchantId);
    }

    private int riskStreak(long merchantId, String period) {

        return jdbc.queryForObject(
                "SELECT risk_streak FROM merchant_level_evaluation "
                        + "WHERE merchant_id = ? AND period = ?",
                Integer.class, merchantId, period);
    }

    private String evaluationAction(long merchantId, String period) {

        return jdbc.queryForObject(
                "SELECT action FROM merchant_level_evaluation "
                        + "WHERE merchant_id = ? AND period = ?",
                String.class, merchantId, period);
    }

    private int evaluationCount(long merchantId, String period) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM merchant_level_evaluation "
                        + "WHERE merchant_id = ? AND period = ?",
                Integer.class, merchantId, period);
    }

    private int autoHistoryCount(long merchantId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM merchant_level_history "
                        + "WHERE merchant_id = ? AND change_type = 'AUTO'",
                Integer.class, merchantId);
    }

    private void assertSnapshot(long orderItemId) {

        assertEquals(0, new BigDecimal("0.0010").compareTo(
                jdbc.queryForObject(
                        "SELECT fee_rate FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));
        assertEquals(0, new BigDecimal("0.10").compareTo(
                jdbc.queryForObject(
                        "SELECT fee_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));
        assertEquals(0, new BigDecimal("99.90").compareTo(
                jdbc.queryForObject(
                        "SELECT seller_amount FROM settlement_record "
                                + "WHERE order_item_id = ?",
                        BigDecimal.class, orderItemId)));
    }

    private BigDecimal balanceOf(long userId) {

        return jdbc.queryForObject(
                "SELECT balance FROM wallet WHERE user_id = ?",
                BigDecimal.class, userId);
    }

    private BigDecimal platformBalance() {

        return jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class);
    }

    private void ensureEvaluationSchema() {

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
                        + "CONSTRAINT `fk_merchant_level_history_merchant` "
                        + "FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),"
                        + "CONSTRAINT `fk_merchant_level_history_operator` "
                        + "FOREIGN KEY (`operator_id`) REFERENCES `sys_user` (`id`)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 "
                        + "COLLATE=utf8mb4_0900_ai_ci"
        );

        ensureColumn("merchant_level_history", "change_type",
                "ALTER TABLE merchant_level_history "
                        + "ADD COLUMN change_type varchar(20) NOT NULL "
                        + "DEFAULT 'MANUAL'");
        ensureColumn("merchant_level_history", "evaluation_period",
                "ALTER TABLE merchant_level_history "
                        + "ADD COLUMN evaluation_period char(7) DEFAULT NULL");

        jdbc.execute(
                "ALTER TABLE merchant_level_history "
                        + "MODIFY COLUMN operator_id bigint DEFAULT NULL"
        );

        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS `merchant_level_evaluation` ("
                        + "`id` bigint NOT NULL AUTO_INCREMENT,"
                        + "`merchant_id` bigint NOT NULL,"
                        + "`period` char(7) NOT NULL,"
                        + "`evaluated_at` datetime NOT NULL,"
                        + "`valid_review_count` int NOT NULL DEFAULT 0,"
                        + "`average_rating` decimal(3,2) DEFAULT NULL,"
                        + "`satisfaction_rate` decimal(5,2) DEFAULT NULL,"
                        + "`settled_amount` decimal(14,2) NOT NULL DEFAULT 0.00,"
                        + "`completed_order_count` int NOT NULL DEFAULT 0,"
                        + "`risk_flag` tinyint(1) NOT NULL DEFAULT 0,"
                        + "`risk_streak` int NOT NULL DEFAULT 0,"
                        + "`action` varchar(20) NOT NULL DEFAULT 'NONE',"
                        + "`old_level` tinyint NOT NULL,"
                        + "`new_level` tinyint NOT NULL,"
                        + "`old_fee_rate` decimal(5,4) NOT NULL,"
                        + "`new_fee_rate` decimal(5,4) NOT NULL,"
                        + "`reason` varchar(500) NOT NULL,"
                        + "`created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                        + "PRIMARY KEY (`id`),"
                        + "UNIQUE KEY `uk_eval_merchant_period` (`merchant_id`, `period`),"
                        + "KEY `idx_eval_period` (`period`),"
                        + "CONSTRAINT `fk_eval_merchant` "
                        + "FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 "
                        + "COLLATE=utf8mb4_0900_ai_ci"
        );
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

    private void cleanTestData() {

        for (Long merchantId : merchantIds) {
            jdbc.update("DELETE FROM merchant_level_evaluation WHERE merchant_id = ?",
                    merchantId);
            jdbc.update("DELETE FROM merchant_level_history WHERE merchant_id = ?",
                    merchantId);
        }

        for (Long orderItemId : orderItemIds) {
            jdbc.update("DELETE FROM return_request WHERE order_item_id = ?",
                    orderItemId);
            jdbc.update("DELETE FROM review WHERE order_item_id = ?",
                    orderItemId);
            jdbc.update("DELETE FROM settlement_record WHERE order_item_id = ?",
                    orderItemId);
            jdbc.update("DELETE FROM order_item WHERE id = ?", orderItemId);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM wallet_record WHERE user_id = ?", userId);
        }

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM platform_flow WHERE order_id = ?", orderId);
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

        for (Long merchantId : merchantIds) {
            jdbc.update("DELETE FROM merchant WHERE id = ?", merchantId);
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
