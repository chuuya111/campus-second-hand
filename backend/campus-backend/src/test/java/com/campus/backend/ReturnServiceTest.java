package com.campus.backend;

import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.dto.ReturnRequestResponse;
import com.campus.backend.service.ReturnService;
import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A5 退货申请与商家审核测试。
 *
 * <p>只连接 campus_second_hand_test；所有数据使用 S3B2_RET_ 前缀并在结束后按外键顺序清理，
 * 平台账户余额测试后恢复原值。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import({TestDatabaseGuardConfig.class, ReturnServiceTest.FixedClockConfig.class})
class ReturnServiceTest {

    private static final String PREFIX = "S3B2_RET_";

    /** 固定时钟，用于确定性验证恰好 24 小时的申请边界 */
    private static final LocalDateTime FIXED_NOW =
            LocalDateTime.of(2026, 1, 15, 12, 0, 0);

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(
                    FIXED_NOW.atZone(ZoneId.systemDefault()).toInstant(),
                    ZoneId.systemDefault()
            );
        }
    }

    private static final BigDecimal ITEM_AMOUNT = new BigDecimal("100.00");
    private static final BigDecimal FEE_AMOUNT = new BigDecimal("0.10");
    private static final BigDecimal SELLER_AMOUNT = new BigDecimal("99.90");
    private static final BigDecimal PLATFORM_BASE = new BigDecimal("1000.00");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private ReturnService returnService;

    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> merchantIds = new ArrayList<>();
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> merchantOrderIds = new ArrayList<>();
    private final List<Long> orderItemIds = new ArrayList<>();
    private final List<Long> settlementIds = new ArrayList<>();

    private BigDecimal platformOriginal;

    private long buyerId;
    private long buyer2Id;
    private long sellerUserId;
    private long otherMerchantUserId;

    private long merchantId;
    private long otherMerchantId;

    private long productId;
    private long orderId;
    private long merchantOrderId;
    private long orderItemId;

    private String buyerToken;
    private String buyer2Token;
    private String sellerToken;
    private String otherMerchantToken;

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals(
                TestDatabaseGuard.REQUIRED_DATABASE,
                jdbc.queryForObject("SELECT DATABASE()", String.class)
        );

        cleanTestData();

        platformOriginal = jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class
        );

        jdbc.update(
                "UPDATE platform_account SET balance = ? WHERE id = 1",
                PLATFORM_BASE
        );

        buyerId = createUser(PREFIX + "buyer", "USER");
        buyer2Id = createUser(PREFIX + "buyer2", "USER");
        sellerUserId = createUser(PREFIX + "seller", "USER");
        otherMerchantUserId = createUser(PREFIX + "seller2", "USER");

        merchantId = createMerchant(sellerUserId, PREFIX + "shopA");
        otherMerchantId = createMerchant(
                otherMerchantUserId, PREFIX + "shopB");

        createWallet(buyerId, BigDecimal.ZERO);
        createWallet(buyer2Id, BigDecimal.ZERO);
        createWallet(sellerUserId, SELLER_AMOUNT);
        createWallet(otherMerchantUserId, BigDecimal.ZERO);

        productId = createProduct(merchantId);

        LocalDateTime paidAndCompletedAt = FIXED_NOW.minusHours(1);

        orderId = insertAndReturnId(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "paid_at, completed_at) VALUES (?, ?, ?, 'COMPLETED', ?, ?)",
                PREFIX + "ORDER_" + System.nanoTime(),
                buyerId,
                ITEM_AMOUNT,
                paidAndCompletedAt,
                paidAndCompletedAt
        );
        orderIds.add(orderId);

        merchantOrderId = insertAndReturnId(
                "INSERT INTO merchant_order(order_id, merchant_id, sub_order_no, "
                        + "total_amount, status, completed_at) "
                        + "VALUES (?, ?, ?, ?, 'COMPLETED', ?)",
                orderId,
                merchantId,
                PREFIX + "SUB_" + System.nanoTime(),
                ITEM_AMOUNT,
                paidAndCompletedAt
        );
        merchantOrderIds.add(merchantOrderId);

        orderItemId = insertAndReturnId(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount) "
                        + "VALUES (?, ?, ?, ?, 1, ?)",
                merchantOrderId,
                productId,
                "S3B2 退货测试商品",
                ITEM_AMOUNT,
                ITEM_AMOUNT
        );
        orderItemIds.add(orderItemId);

        settlementIds.add(insertAndReturnId(
                "INSERT INTO settlement_record(order_item_id, merchant_id, "
                        + "total_amount, fee_rate, fee_amount, seller_amount, "
                        + "status, settled_at) "
                        + "VALUES (?, ?, ?, 0.0010, ?, ?, 'SETTLED', NOW())",
                orderItemId,
                merchantId,
                ITEM_AMOUNT,
                FEE_AMOUNT,
                SELLER_AMOUNT
        ));

        buyerToken = "Bearer " + jwtUtil.generateToken(
                buyerId, PREFIX + "buyer");
        buyer2Token = "Bearer " + jwtUtil.generateToken(
                buyer2Id, PREFIX + "buyer2");
        sellerToken = "Bearer " + jwtUtil.generateToken(
                sellerUserId, PREFIX + "seller");
        otherMerchantToken = "Bearer " + jwtUtil.generateToken(
                otherMerchantUserId, PREFIX + "seller2");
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
        }
    }

    // ==================== 申请 ====================

    @Test
    void shouldApplyWithin24Hours() {

        ReturnRequestResponse response = returnService.apply(
                buyerToken,
                applyRequest()
        );

        assertEquals("PENDING", response.getStatus());
        assertEquals(0, ITEM_AMOUNT.compareTo(response.getAmount()));
        assertEquals(1, returnCount());

        Long returnUserId = jdbc.queryForObject(
                "SELECT user_id FROM return_request WHERE id = ?",
                Long.class,
                response.getId()
        );

        assertEquals(buyerId, returnUserId);
    }

    @Test
    void shouldRejectApplicationAfter24Hours() {

        jdbc.update(
                "UPDATE merchant_order SET completed_at = ? WHERE id = ?",
                FIXED_NOW.minusHours(25),
                merchantOrderId
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyerToken, applyRequest())
        );

        assertTrue(error.getMessage().contains("24小时"));
        assertEquals(0, returnCount());
    }

    @Test
    void shouldRejectApplicationByNonOwner() {

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyer2Token, applyRequest())
        );

        assertTrue(error.getMessage().contains("无权申请"));
        assertEquals(0, returnCount());
    }

    @Test
    void shouldRejectApplicationWhenSubOrderNotCompleted() {

        jdbc.update(
                "UPDATE merchant_order SET status = 'PAID', completed_at = NULL "
                        + "WHERE id = ?",
                merchantOrderId
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyerToken, applyRequest())
        );

        assertTrue(error.getMessage().contains("不允许申请退货"));
        assertEquals(0, returnCount());
    }

    @Test
    void shouldRejectDuplicateApplication() {

        returnService.apply(buyerToken, applyRequest());

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyerToken, applyRequest())
        );

        assertTrue(error.getMessage().contains("已提交过退货申请"));
        assertEquals(1, returnCount());
    }

    @Test
    void shouldAllowApplicationExactlyAt24HourBoundary() {

        // 固定时钟下完成时间恰好为 24 小时前，边界应允许申请
        jdbc.update(
                "UPDATE merchant_order SET completed_at = ? WHERE id = ?",
                FIXED_NOW.minusHours(24),
                merchantOrderId
        );

        ReturnRequestResponse response = returnService.apply(
                buyerToken,
                applyRequest()
        );

        assertEquals("PENDING", response.getStatus());
        assertEquals(1, returnCount());
    }

    @Test
    void shouldRejectApplicationWhenCompletedAtMissing() {

        jdbc.update(
                "UPDATE merchant_order SET completed_at = NULL WHERE id = ?",
                merchantOrderId
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyerToken, applyRequest())
        );

        assertTrue(error.getMessage().contains("缺少确认收货时间"));
        assertEquals(0, returnCount());
    }

    @Test
    void shouldAllowOnlyOneConcurrentApplicationForSameItem() throws Exception {

        int threads = 2;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {

                futures.add(pool.submit(() -> {
                    startGate.await();

                    try {
                        returnService.apply(buyerToken, applyRequest());
                        return "OK";
                    } catch (Exception e) {
                        return "ERROR:" + e.getMessage();
                    }
                }));
            }

            startGate.countDown();

            int success = 0;
            int businessFailure = 0;

            for (Future<String> future : futures) {

                String result = future.get(20, TimeUnit.SECONDS);

                if ("OK".equals(result)) {
                    success++;
                } else {
                    businessFailure++;
                    assertTrue(
                            result.contains("已提交过退货申请"),
                            "并发失败请求必须返回明确业务错误，实际：" + result
                    );
                }
            }

            assertEquals(1, success, "同一明细并发申请只能成功一次");
            assertEquals(1, businessFailure, "另一个并发请求必须失败");
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, returnCount(), "数据库只能存在一条退货申请");

        // 仅一条申请被审核通过，资金只能退一次
        Long returnId = jdbc.queryForObject(
                "SELECT id FROM return_request WHERE order_item_id = ?",
                Long.class,
                orderItemId
        );

        returnService.audit(
                sellerToken,
                returnId,
                auditRequest("APPROVED", "同意退货")
        );

        assertEquals(0, ITEM_AMOUNT.compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerUserId)));
        assertEquals(2, returnWalletRecordCount(), "退款与冲正流水各一条，不得重复");
    }

    // ==================== 审核权限 ====================

    @Test
    void shouldRejectAuditByOtherMerchant() {

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.audit(
                        otherMerchantToken,
                        applied.getId(),
                        auditRequest("APPROVED", null))
        );

        assertTrue(error.getMessage().contains("无权审核"));
        assertEquals("PENDING", returnStatus(applied.getId()));
        assertEquals(
                0,
                BigDecimal.ZERO.compareTo(returnBalanceDelta(buyerId)),
                "越权审核被拒后买家余额不得变化"
        );
    }

    // ==================== 审核通过与资金冲正 ====================

    @Test
    void shouldRefundAndReverseSettlementWhenApproved() {

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        ReturnRequestResponse audited = returnService.audit(
                sellerToken,
                applied.getId(),
                auditRequest("APPROVED", "同意退货")
        );

        assertEquals("APPROVED", audited.getStatus());

        assertEquals(0, ITEM_AMOUNT.compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, new BigDecimal("999.90").compareTo(
                platformBalance()));

        assertEquals("REFUNDED", jdbc.queryForObject(
                "SELECT status FROM merchant_order WHERE id = ?",
                String.class,
                merchantOrderId
        ));

        assertEquals("REFUNDED", jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?",
                String.class,
                orderId
        ));

        String refundBusinessNo = "RETURN-REFUND-" + applied.getId();
        String clawbackBusinessNo = "RETURN-CLAWBACK-" + applied.getId();

        Map<String, Object> refundRecord = jdbc.queryForMap(
                "SELECT record_type, amount FROM wallet_record "
                        + "WHERE business_no = ?",
                refundBusinessNo
        );
        assertEquals("RETURN_REFUND", refundRecord.get("record_type"));
        assertEquals(0, ITEM_AMOUNT.compareTo(
                (BigDecimal) refundRecord.get("amount")));

        Map<String, Object> clawbackRecord = jdbc.queryForMap(
                "SELECT record_type, amount FROM wallet_record "
                        + "WHERE business_no = ?",
                clawbackBusinessNo
        );
        assertEquals("RETURN_CLAWBACK", clawbackRecord.get("record_type"));
        assertEquals(0, SELLER_AMOUNT.negate().compareTo(
                (BigDecimal) clawbackRecord.get("amount")));

        List<Map<String, Object>> flows = jdbc.queryForList(
                "SELECT record_type, amount FROM platform_flow "
                        + "WHERE order_id = ? AND record_type IN "
                        + "('RETURN_REFUND','RETURN_CLAWBACK')",
                orderId
        );

        assertEquals(2, flows.size());
    }

    @Test
    void shouldRefundOnlyReturnedItemWhenSubOrderHasTwoItems() {

        BigDecimal secondAmount = new BigDecimal("50.00");
        BigDecimal secondFee = new BigDecimal("0.05");
        BigDecimal secondSeller = new BigDecimal("49.95");
        BigDecimal combinedAmount = ITEM_AMOUNT.add(secondAmount);

        jdbc.update(
                "UPDATE orders SET total_amount = ? WHERE id = ?",
                combinedAmount,
                orderId
        );
        jdbc.update(
                "UPDATE merchant_order SET total_amount = ? WHERE id = ?",
                combinedAmount,
                merchantOrderId
        );
        jdbc.update(
                "UPDATE wallet SET balance = ? WHERE user_id = ?",
                SELLER_AMOUNT.add(secondSeller),
                sellerUserId
        );

        long secondProductId = insertAndReturnId(
                "INSERT INTO product(merchant_id, name, price, stock, status, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', 0)",
                merchantId,
                "S3B2 第二件商品",
                secondAmount
        );
        productIds.add(secondProductId);

        long secondItemId = insertAndReturnId(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount) "
                        + "VALUES (?, ?, ?, ?, 1, ?)",
                merchantOrderId,
                secondProductId,
                "S3B2 第二件商品",
                secondAmount,
                secondAmount
        );
        orderItemIds.add(secondItemId);

        settlementIds.add(insertAndReturnId(
                "INSERT INTO settlement_record(order_item_id, merchant_id, "
                        + "total_amount, fee_rate, fee_amount, seller_amount, "
                        + "status, settled_at) "
                        + "VALUES (?, ?, ?, 0.0010, ?, ?, 'SETTLED', NOW())",
                secondItemId,
                merchantId,
                secondAmount,
                secondFee,
                secondSeller
        ));

        // 只退第一件商品
        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        returnService.audit(
                sellerToken,
                applied.getId(),
                auditRequest("APPROVED", "同意退还第一件商品")
        );

        // 买家只收到第一件退款；商家只扣第一件已结算货款；平台只退第一件手续费
        assertEquals(0, ITEM_AMOUNT.compareTo(balanceOf(buyerId)));
        assertEquals(0, secondSeller.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, new BigDecimal("999.90").compareTo(platformBalance()));

        // 第二件商品的结算快照完全不受影响
        Map<String, Object> secondSettlement = jdbc.queryForMap(
                "SELECT total_amount, fee_amount, seller_amount, status "
                        + "FROM settlement_record WHERE order_item_id = ?",
                secondItemId
        );

        assertEquals(0, secondAmount.compareTo(
                (BigDecimal) secondSettlement.get("total_amount")));
        assertEquals(0, secondFee.compareTo(
                (BigDecimal) secondSettlement.get("fee_amount")));
        assertEquals(0, secondSeller.compareTo(
                (BigDecimal) secondSettlement.get("seller_amount")));
        assertEquals("SETTLED", secondSettlement.get("status"));

        // 第二件商品没有退货申请，第一件仅一条
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM return_request WHERE order_item_id = ?",
                Integer.class,
                secondItemId
        ));
        assertEquals(1, returnCount());

        // 部分退货后子订单与主订单保持已完成
        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT status FROM merchant_order WHERE id = ?",
                String.class,
                merchantOrderId
        ));
        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?",
                String.class,
                orderId
        ));

        // 资金流水：买家退款 +100.00、商家冲正 -99.90，共两条
        assertEquals(2, returnWalletRecordCount());

        Map<String, Object> refundRecord = jdbc.queryForMap(
                "SELECT record_type, amount FROM wallet_record "
                        + "WHERE business_no = ?",
                "RETURN-REFUND-" + applied.getId()
        );
        assertEquals("RETURN_REFUND", refundRecord.get("record_type"));
        assertEquals(0, ITEM_AMOUNT.compareTo(
                (BigDecimal) refundRecord.get("amount")));

        Map<String, Object> clawbackRecord = jdbc.queryForMap(
                "SELECT record_type, amount FROM wallet_record "
                        + "WHERE business_no = ?",
                "RETURN-CLAWBACK-" + applied.getId()
        );
        assertEquals("RETURN_CLAWBACK", clawbackRecord.get("record_type"));
        assertEquals(0, SELLER_AMOUNT.negate().compareTo(
                (BigDecimal) clawbackRecord.get("amount")));

        List<Map<String, Object>> flows = jdbc.queryForList(
                "SELECT record_type, amount FROM platform_flow "
                        + "WHERE order_id = ? AND record_type IN "
                        + "('RETURN_REFUND','RETURN_CLAWBACK') ORDER BY id",
                orderId
        );

        assertEquals(2, flows.size());
        assertEquals("RETURN_CLAWBACK", flows.get(0).get("record_type"));
        assertEquals(0, SELLER_AMOUNT.compareTo(
                (BigDecimal) flows.get(0).get("amount")));
        assertEquals("RETURN_REFUND", flows.get(1).get("record_type"));
        assertEquals(0, ITEM_AMOUNT.negate().compareTo(
                (BigDecimal) flows.get(1).get("amount")));
    }

    @Test
    void shouldRejectRepeatedAuditWithoutDoubleRefund() {

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        returnService.audit(
                sellerToken,
                applied.getId(),
                auditRequest("APPROVED", "同意退货")
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.audit(
                        sellerToken,
                        applied.getId(),
                        auditRequest("APPROVED", "再次通过"))
        );

        assertTrue(error.getMessage().contains("已审核"));

        assertEquals(0, ITEM_AMOUNT.compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerUserId)));
        assertEquals(2, returnWalletRecordCount());
    }

    @Test
    void shouldRejectWithoutRemarkAndNotTouchFunds() {

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> returnService.audit(
                        sellerToken,
                        applied.getId(),
                        auditRequest("REJECTED", "  ")
                )
        );

        assertEquals("PENDING", returnStatus(applied.getId()));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(buyerId)));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, returnWalletRecordCount());
    }

    @Test
    void shouldRejectWithReasonAndNotTouchFunds() {

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        ReturnRequestResponse audited = returnService.audit(
                sellerToken,
                applied.getId(),
                auditRequest("REJECTED", "商品已使用，不符合退货条件")
        );

        assertEquals("REJECTED", audited.getStatus());
        assertEquals("商品已使用，不符合退货条件",
                audited.getMerchantRemark());

        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(buyerId)));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, PLATFORM_BASE.compareTo(platformBalance()));
        assertEquals(0, returnWalletRecordCount());

        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT status FROM merchant_order WHERE id = ?",
                String.class,
                merchantOrderId
        ));
    }

    // ==================== 回滚 ====================

    @Test
    void shouldRollbackWhenMerchantWalletInsufficient() {

        jdbc.update(
                "UPDATE wallet SET balance = 0.00 WHERE user_id = ?",
                sellerUserId
        );

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.audit(
                        sellerToken,
                        applied.getId(),
                        auditRequest("APPROVED", "同意退货"))
        );

        assertTrue(error.getMessage().contains("商家钱包余额不足"));

        assertEquals("PENDING", returnStatus(applied.getId()));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(buyerId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, PLATFORM_BASE.compareTo(platformBalance()));
        assertEquals(0, returnWalletRecordCount());
        assertEquals(0, returnPlatformFlowCount());
    }

    @Test
    void shouldRollbackWhenPlatformAccountInsufficient() {

        // 平台先收回商家货款 99.90，再退款 100.00 时失败，验证整体回滚
        jdbc.update(
                "UPDATE platform_account SET balance = 0.00 WHERE id = 1"
        );

        ReturnRequestResponse applied = returnService.apply(
                buyerToken,
                applyRequest()
        );

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.audit(
                        sellerToken,
                        applied.getId(),
                        auditRequest("APPROVED", "同意退货"))
        );

        assertTrue(error.getMessage().contains("平台账户余额不足")
                || error.getMessage().contains("退款失败"));

        assertEquals("PENDING", returnStatus(applied.getId()));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(buyerId)));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerUserId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(platformBalance()));
        assertEquals(0, returnWalletRecordCount());
        assertEquals(0, returnPlatformFlowCount());
    }

    // ==================== 数据构造与清理 ====================

    private ReturnApplyRequest applyRequest() {

        ReturnApplyRequest request = new ReturnApplyRequest();
        request.setOrderItemId(orderItemId);
        request.setReason("商品与描述不符，申请退货");

        return request;
    }

    private ReturnAuditRequest auditRequest(String decision, String remark) {

        ReturnAuditRequest request = new ReturnAuditRequest();
        request.setDecision(decision);
        request.setRemark(remark);

        return request;
    }

    private long createUser(String username, String role) {

        long id = insertAndReturnId(
                "INSERT INTO sys_user(username, password, real_name, role, status) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE')",
                username,
                "test-password",
                "S3B2 退货测试用户",
                role
        );

        userIds.add(id);

        return id;
    }

    private long createMerchant(long userId, String shopName) {

        long id = insertAndReturnId(
                "INSERT INTO merchant(user_id, shop_name, audit_status) "
                        + "VALUES (?, ?, 'APPROVED')",
                userId,
                shopName
        );

        merchantIds.add(id);

        return id;
    }

    private void createWallet(long userId, BigDecimal balance) {

        jdbc.update(
                "INSERT INTO wallet(user_id, balance) VALUES (?, ?)",
                userId,
                balance
        );
    }

    private long createProduct(long merchantIdValue) {

        long id = insertAndReturnId(
                "INSERT INTO product(merchant_id, name, price, stock, status, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', 0)",
                merchantIdValue,
                "S3B2 退货测试商品",
                ITEM_AMOUNT
        );

        productIds.add(id);

        return id;
    }

    private long insertAndReturnId(String sql, Object... args) {

        jdbc.update(sql, args);

        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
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

    private int returnCount() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM return_request WHERE order_item_id = ?",
                Integer.class,
                orderItemId
        );
    }

    private String returnStatus(long returnId) {
        return jdbc.queryForObject(
                "SELECT status FROM return_request WHERE id = ?",
                String.class,
                returnId
        );
    }

    private int returnWalletRecordCount() {

        int count = 0;

        for (Long userId : userIds) {
            count += jdbc.queryForObject(
                    "SELECT COUNT(*) FROM wallet_record WHERE user_id = ?",
                    Integer.class,
                    userId
            );
        }

        return count;
    }

    private int returnPlatformFlowCount() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM platform_flow WHERE order_id = ?",
                Integer.class,
                orderId
        );
    }

    private BigDecimal returnBalanceDelta(long userId) {
        return balanceOf(userId);
    }

    private void cleanTestData() {

        for (Long itemId : orderItemIds) {
            jdbc.update("DELETE FROM return_request WHERE order_item_id = ?", itemId);
            jdbc.update("DELETE FROM settlement_record WHERE order_item_id = ?", itemId);
            jdbc.update("DELETE FROM order_item WHERE id = ?", itemId);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM wallet_record WHERE user_id = ?", userId);
        }

        for (Long orderIdValue : orderIds) {
            jdbc.update("DELETE FROM platform_flow WHERE order_id = ?", orderIdValue);
        }

        for (Long merchantOrderIdValue : merchantOrderIds) {
            jdbc.update(
                    "DELETE FROM merchant_order WHERE id = ?",
                    merchantOrderIdValue
            );
        }

        for (Long orderIdValue : orderIds) {
            jdbc.update("DELETE FROM orders WHERE id = ?", orderIdValue);
        }

        for (Long productIdValue : productIds) {
            jdbc.update("DELETE FROM product WHERE id = ?", productIdValue);
        }

        for (Long merchantIdValue : merchantIds) {
            jdbc.update("DELETE FROM merchant WHERE id = ?", merchantIdValue);
        }

        for (Long userId : userIds) {
            jdbc.update("DELETE FROM wallet WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }

        orderItemIds.clear();
        settlementIds.clear();
        merchantOrderIds.clear();
        orderIds.clear();
        productIds.clear();
        merchantIds.clear();
        userIds.clear();
    }
}
