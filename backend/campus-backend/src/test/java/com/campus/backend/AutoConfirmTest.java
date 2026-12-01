package com.campus.backend;

import com.campus.backend.dto.ReceiptConfirmResponse;
import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.service.MerchantOrderService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A7 自动确认收货测试。
 *
 * <p>只连接 campus_second_hand_test，测试数据使用 S3B3_ 前缀并在结束后清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class AutoConfirmTest {

    private static final String PREFIX = "S3B3_";

    private static final BigDecimal ITEM_AMOUNT = new BigDecimal("100.00");
    private static final BigDecimal FEE_AMOUNT = new BigDecimal("0.10");
    private static final BigDecimal SELLER_AMOUNT = new BigDecimal("99.90");
    private static final BigDecimal PLATFORM_BASE = new BigDecimal("10000.00");

    private static final String AUTH_PREFIX = "Bearer ";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MerchantOrderService merchantOrderService;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private ReturnService returnService;

    @Autowired
    private JwtUtil jwtUtil;

    private long sequence;

    private long buyerId;
    private long sellerAUserId;
    private long sellerBUserId;
    private long merchantAId;
    private long merchantBId;
    private long productAId;
    private long productBId;

    private String buyerToken;

    private BigDecimal originalPlatformBalance;

    private final List<Long> testUserIds = new ArrayList<>();
    private final List<Long> merchantIds = new ArrayList<>();
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> merchantOrderIds = new ArrayList<>();
    private final List<Long> orderItemIds = new ArrayList<>();

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals("campus_second_hand_test", jdbc.queryForObject(
                "SELECT DATABASE()", String.class));

        buyerId = createUser("buyer", "USER");
        sellerAUserId = createUser("sellerA", "USER");
        sellerBUserId = createUser("sellerB", "USER");

        merchantAId = createMerchant(sellerAUserId, "A店");
        merchantBId = createMerchant(sellerBUserId, "B店");

        productAId = createProduct(merchantAId, "商品A");
        productBId = createProduct(merchantBId, "商品B");

        createWallet(buyerId, new BigDecimal("1000.00"));
        createWallet(sellerAUserId, BigDecimal.ZERO);
        createWallet(sellerBUserId, BigDecimal.ZERO);

        originalPlatformBalance = jdbc.queryForObject(
                "SELECT balance FROM platform_account WHERE id = 1",
                BigDecimal.class
        );
        jdbc.update(
                "UPDATE platform_account SET balance = ? WHERE id = 1",
                PLATFORM_BASE
        );

        buyerToken = AUTH_PREFIX + jwtUtil.generateToken(
                buyerId, PREFIX + "buyer");
    }

    @AfterEach
    void tearDown() {

        jdbc.update("DELETE FROM return_request WHERE user_id IN (?, ?, ?)",
                buyerId, sellerAUserId, sellerBUserId);

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM platform_flow WHERE order_id = ?", orderId);
        }

        for (Long userId : testUserIds) {
            jdbc.update("DELETE FROM wallet_record WHERE user_id = ?", userId);
        }

        for (Long merchantId : merchantIds) {
            jdbc.update("DELETE FROM settlement_record WHERE merchant_id = ?",
                    merchantId);
        }

        for (Long merchantOrderId : merchantOrderIds) {
            jdbc.update("DELETE FROM order_item WHERE merchant_order_id = ?",
                    merchantOrderId);
            jdbc.update("DELETE FROM merchant_order WHERE id = ?",
                    merchantOrderId);
        }

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM orders WHERE id = ?", orderId);
        }

        for (Long productId : productIds) {
            jdbc.update("DELETE FROM product WHERE id = ?", productId);
        }

        for (Long userId : testUserIds) {
            jdbc.update("DELETE FROM wallet WHERE user_id = ?", userId);
        }

        for (Long merchantId : merchantIds) {
            jdbc.update("DELETE FROM merchant WHERE id = ?", merchantId);
        }

        for (Long userId : testUserIds) {
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }

        jdbc.update(
                "UPDATE platform_account SET balance = ? WHERE id = 1",
                originalPlatformBalance
        );
    }

    // ==================== 1. 超过 7 天自动确认 ====================

    @Test
    void shouldAutoConfirmPaidMerchantOrderOlderThanSevenDays() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        long orderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, ITEM_AMOUNT, paidAt);
        long itemId = createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        List<Long> candidates = merchantOrderMapper
                .selectAutoConfirmCandidateIds(
                        LocalDateTime.now().minusDays(7), 0L, 1000);
        assertTrue(candidates.contains(merchantOrderId),
                "超过 7 天的 PAID 子订单应进入候选");

        ReceiptConfirmResponse response =
                merchantOrderService.autoConfirmReceipt(merchantOrderId);

        assertEquals("COMPLETED", response.getMerchantOrderStatus());
        assertEquals("COMPLETED", merchantOrderStatus(merchantOrderId));
        assertEquals("COMPLETED", orderStatus(orderId));
        assertNotNull(completedAt(merchantOrderId), "子订单 completed_at 必须写入");
        assertNotNull(jdbc.queryForObject(
                "SELECT completed_at FROM orders WHERE id = ?",
                LocalDateTime.class, orderId));

        // 结算只发生一次，金额正确
        assertEquals(1, settlementCount(merchantAId));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerAUserId)));
        assertEquals(0, PLATFORM_BASE.subtract(SELLER_AMOUNT)
                .compareTo(platformBalance()));
        assertEquals(1, merchantIncomeRecordCount(sellerAUserId));
        assertEquals(1, merchantSettlementFlowCount(orderId));
        assertEquals("SETTLED", jdbc.queryForObject(
                "SELECT status FROM settlement_record WHERE order_item_id = ?",
                String.class, itemId));

        assertTrue(!merchantOrderMapper.selectAutoConfirmCandidateIds(
                        LocalDateTime.now().minusDays(7), 0L, 1000)
                .contains(merchantOrderId),
                "已完成的子订单不应再次进入候选");
    }

    // ==================== 2. 未超过 7 天不处理 ====================

    @Test
    void shouldNotAutoConfirmWithinSevenDays() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(6);
        long orderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        assertTrue(!merchantOrderMapper.selectAutoConfirmCandidateIds(
                        LocalDateTime.now().minusDays(7), 0L, 1000)
                .contains(merchantOrderId));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> merchantOrderService.autoConfirmReceipt(merchantOrderId)
        );

        assertTrue(error.getMessage().contains("未达到自动确认收货期限"));
        assertEquals("PAID", merchantOrderStatus(merchantOrderId));
        assertNull(completedAt(merchantOrderId));
        assertEquals(0, settlementCount(merchantAId));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerAUserId)));
    }

    // ==================== 3. 不符合状态不处理 ====================

    @Test
    void shouldNotAutoConfirmCancelledCompletedOrRefundedOrders() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);

        // 已取消主订单下的 PAID 子订单
        long cancelledOrderId = createOrder(paidAt, "CANCELLED", ITEM_AMOUNT);
        long cancelledMoId = createMerchantOrder(
                cancelledOrderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(cancelledMoId, productAId, ITEM_AMOUNT);

        // 已完成子订单
        long completedOrderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long completedMoId = createMerchantOrder(
                completedOrderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(completedMoId, productAId, ITEM_AMOUNT);
        jdbc.update("UPDATE merchant_order SET status = 'COMPLETED', "
                + "completed_at = ? WHERE id = ?", paidAt, completedMoId);

        // 已退款子订单
        long refundedOrderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long refundedMoId = createMerchantOrder(
                refundedOrderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(refundedMoId, productAId, ITEM_AMOUNT);
        jdbc.update("UPDATE merchant_order SET status = 'REFUNDED' WHERE id = ?",
                refundedMoId);

        List<Long> candidates = merchantOrderMapper
                .selectAutoConfirmCandidateIds(
                        LocalDateTime.now().minusDays(7), 0L, 1000);

        assertTrue(!candidates.contains(cancelledMoId));
        assertTrue(!candidates.contains(completedMoId));
        assertTrue(!candidates.contains(refundedMoId));

        assertThrows(IllegalArgumentException.class,
                () -> merchantOrderService.autoConfirmReceipt(cancelledMoId));
        assertThrows(IllegalArgumentException.class,
                () -> merchantOrderService.autoConfirmReceipt(completedMoId));
        assertThrows(IllegalArgumentException.class,
                () -> merchantOrderService.autoConfirmReceipt(refundedMoId));

        assertEquals("PAID", merchantOrderStatus(cancelledMoId));
        assertEquals("COMPLETED", merchantOrderStatus(completedMoId));
        assertEquals("REFUNDED", merchantOrderStatus(refundedMoId));
        assertEquals(0, settlementCount(merchantAId));
    }

    // ==================== 4. 多商家订单按子订单处理 ====================

    @Test
    void shouldConfirmEachMerchantOrderIndependently() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        BigDecimal total = ITEM_AMOUNT.add(ITEM_AMOUNT);

        long orderId = createOrder(paidAt, "PAID", total);
        long moAId = createMerchantOrder(orderId, merchantAId, ITEM_AMOUNT, paidAt);
        long moBId = createMerchantOrder(orderId, merchantBId, ITEM_AMOUNT, paidAt);
        createOrderItem(moAId, productAId, ITEM_AMOUNT);
        createOrderItem(moBId, productBId, ITEM_AMOUNT);

        merchantOrderService.autoConfirmReceipt(moAId);

        assertEquals("COMPLETED", merchantOrderStatus(moAId));
        assertEquals("PAID", merchantOrderStatus(moBId));
        assertEquals("PAID", orderStatus(orderId));
        assertNull(jdbc.queryForObject(
                "SELECT completed_at FROM orders WHERE id = ?",
                LocalDateTime.class, orderId),
                "未全部完成时主订单 completed_at 必须为空");

        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerAUserId)));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerBUserId)));

        merchantOrderService.autoConfirmReceipt(moBId);

        assertEquals("COMPLETED", merchantOrderStatus(moBId));
        assertEquals("COMPLETED", orderStatus(orderId));
        assertNotNull(jdbc.queryForObject(
                "SELECT completed_at FROM orders WHERE id = ?",
                LocalDateTime.class, orderId));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerBUserId)));
        assertEquals(2, settlementCount(merchantAId) + settlementCount(merchantBId));
    }

    // ==================== 5. 重复执行不重复结算 ====================

    @Test
    void shouldSettleOnlyOnceWhenAutoConfirmRepeated() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        long orderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        merchantOrderService.autoConfirmReceipt(merchantOrderId);

        assertThrows(IllegalArgumentException.class,
                () -> merchantOrderService.autoConfirmReceipt(merchantOrderId));

        assertEquals(1, settlementCount(merchantAId));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerAUserId)));
        assertEquals(1, merchantIncomeRecordCount(sellerAUserId));
        assertEquals(1, merchantSettlementFlowCount(orderId));
    }

    // ==================== 6. 手动与自动并发只成功一次 ====================

    @Test
    void shouldAllowOnlyOneConfirmWhenManualAndAutoRunConcurrently()
            throws Exception {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        long orderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, ITEM_AMOUNT, paidAt);
        createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<String>> futures = new ArrayList<>();

        try {
            futures.add(pool.submit(() -> {
                startGate.await();
                try {
                    merchantOrderService.confirmReceipt(buyerToken, merchantOrderId);
                    return "OK";
                } catch (Exception e) {
                    return "ERROR:" + e.getMessage();
                }
            }));

            futures.add(pool.submit(() -> {
                startGate.await();
                try {
                    merchantOrderService.autoConfirmReceipt(merchantOrderId);
                    return "OK";
                } catch (Exception e) {
                    return "ERROR:" + e.getMessage();
                }
            }));

            startGate.countDown();

            int success = 0;

            for (Future<String> future : futures) {
                if ("OK".equals(future.get(20, TimeUnit.SECONDS))) {
                    success++;
                }
            }

            assertEquals(1, success, "手动与自动并发只能有一个成功");
        } finally {
            pool.shutdownNow();
        }

        assertEquals("COMPLETED", merchantOrderStatus(merchantOrderId));
        assertEquals(1, settlementCount(merchantAId));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerAUserId)));
        assertEquals(1, merchantIncomeRecordCount(sellerAUserId));
        assertEquals(1, merchantSettlementFlowCount(orderId));
    }

    // ==================== 7. 自动确认后 24 小时退货期限生效 ====================

    @Test
    void shouldAllowReturnWithin24HoursAfterAutoConfirm() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        long orderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, ITEM_AMOUNT, paidAt);
        long itemId = createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        merchantOrderService.autoConfirmReceipt(merchantOrderId);

        assertNotNull(completedAt(merchantOrderId));

        ReturnApplyRequest request = new ReturnApplyRequest();
        request.setOrderItemId(itemId);
        request.setReason("自动确认后 24 小时内申请退货");

        assertEquals("PENDING",
                returnService.apply(buyerToken, request).getStatus());
        assertEquals(1, returnRequestCount(itemId));

        // 超过 24 小时后拒绝
        long secondOrderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long secondMoId = createMerchantOrder(
                secondOrderId, merchantBId, ITEM_AMOUNT, paidAt);
        long secondItemId = createOrderItem(secondMoId, productBId, ITEM_AMOUNT);

        merchantOrderService.autoConfirmReceipt(secondMoId);
        jdbc.update(
                "UPDATE merchant_order SET completed_at = ? WHERE id = ?",
                LocalDateTime.now().minusHours(25),
                secondMoId
        );

        ReturnApplyRequest expired = new ReturnApplyRequest();
        expired.setOrderItemId(secondItemId);
        expired.setReason("超过 24 小时");

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> returnService.apply(buyerToken, expired)
        );

        assertTrue(error.getMessage().contains("24"));
    }

    // ==================== 8. 单订单异常事务回滚 ====================

    @Test
    void shouldRollbackWhenSettlementFails() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);
        long orderId = createOrder(paidAt, "PAID", new BigDecimal("999.00"));
        long merchantOrderId = createMerchantOrder(
                orderId, merchantAId, new BigDecimal("999.00"), paidAt);
        createOrderItem(merchantOrderId, productAId, ITEM_AMOUNT);

        assertThrows(RuntimeException.class,
                () -> merchantOrderService.autoConfirmReceipt(merchantOrderId));

        assertEquals("PAID", merchantOrderStatus(merchantOrderId),
                "结算失败必须回滚子订单状态");
        assertNull(completedAt(merchantOrderId));
        assertEquals(0, settlementCount(merchantAId));
        assertEquals(0, BigDecimal.ZERO.compareTo(balanceOf(sellerAUserId)));
    }

    // ==================== 9. 前面的订单失败不影响后面的订单 ====================

    @Test
    void shouldProcessLaterOrderAfterEarlierOrderFails() {

        LocalDateTime paidAt = LocalDateTime.now().minusDays(8);

        // 先创建的失败订单：金额与明细不一致，确认时结算必然失败并回滚
        long failingOrderId = createOrder(
                paidAt, "PAID", new BigDecimal("999.00"));
        long failingMoId = createMerchantOrder(
                failingOrderId, merchantAId, new BigDecimal("999.00"), paidAt);
        createOrderItem(failingMoId, productAId, ITEM_AMOUNT);

        // 后创建的正常订单：ID 更大，必须仍能被自动确认
        long validOrderId = createOrder(paidAt, "PAID", ITEM_AMOUNT);
        long validMoId = createMerchantOrder(
                validOrderId, merchantBId, ITEM_AMOUNT, paidAt);
        createOrderItem(validMoId, productBId, ITEM_AMOUNT);

        assertThrows(RuntimeException.class,
                () -> merchantOrderService.autoConfirmReceipt(failingMoId));

        merchantOrderService.autoConfirmReceipt(validMoId);

        assertEquals("PAID", merchantOrderStatus(failingMoId),
                "失败订单应保持 PAID 以便下次重试");
        assertEquals("COMPLETED", merchantOrderStatus(validMoId),
                "后续订单不应被前面的失败订单阻塞");
        assertNotNull(completedAt(validMoId));

        assertEquals(0, settlementCount(merchantAId));
        assertEquals(1, settlementCount(merchantBId));
        assertEquals(0, SELLER_AMOUNT.compareTo(balanceOf(sellerBUserId)));
        assertEquals(1, merchantIncomeRecordCount(sellerBUserId));
    }

    // ==================== 测试辅助 ====================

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

        testUserIds.add(id);
        return id;
    }

    private long createMerchant(long userId, String shopName) {

        jdbc.update(
                "INSERT INTO merchant(user_id, shop_name, level, fee_rate, "
                        + "audit_status, created_at) "
                        + "VALUES (?, ?, 1, 0.0010, 'APPROVED', NOW())",
                userId, PREFIX + shopName
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM merchant WHERE user_id = ?",
                Long.class, userId
        );

        merchantIds.add(id);
        return id;
    }

    private long createProduct(long merchantId, String name) {

        jdbc.update(
                "INSERT INTO product(merchant_id, name, price, stock, status, "
                        + "created_at, updated_at, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', NOW(), NOW(), 0)",
                merchantId, PREFIX + name, ITEM_AMOUNT
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM product WHERE merchant_id = ? AND name = ?",
                Long.class, merchantId, PREFIX + name
        );

        productIds.add(id);
        return id;
    }

    private void createWallet(long userId, BigDecimal balance) {

        jdbc.update(
                "INSERT INTO wallet(user_id, balance, updated_at) "
                        + "VALUES (?, ?, NOW())",
                userId, balance
        );
    }

    private long createOrder(
            LocalDateTime paidAt,
            String status,
            BigDecimal totalAmount) {

        String orderNo = PREFIX + "ORDER_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "created_at, paid_at) VALUES (?, ?, ?, ?, ?, ?)",
                orderNo, buyerId, totalAmount, status, paidAt, paidAt
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM orders WHERE order_no = ?",
                Long.class, orderNo
        );

        orderIds.add(id);
        return id;
    }

    private long createMerchantOrder(
            long orderId,
            long merchantId,
            BigDecimal totalAmount,
            LocalDateTime createdAt) {

        String subOrderNo = PREFIX + "SUB_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO merchant_order(order_id, merchant_id, "
                        + "sub_order_no, total_amount, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 'PAID', ?)",
                orderId, merchantId, subOrderNo, totalAmount, createdAt
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM merchant_order WHERE sub_order_no = ?",
                Long.class, subOrderNo
        );

        merchantOrderIds.add(id);
        return id;
    }

    private long createOrderItem(
            long merchantOrderId,
            long productId,
            BigDecimal amount) {

        jdbc.update(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount, created_at) "
                        + "VALUES (?, ?, ?, ?, 1, ?, NOW())",
                merchantOrderId, productId, PREFIX + "商品", amount, amount
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM order_item WHERE merchant_order_id = ? "
                        + "ORDER BY id DESC LIMIT 1",
                Long.class, merchantOrderId
        );

        orderItemIds.add(id);
        return id;
    }

    private String merchantOrderStatus(long merchantOrderId) {

        return jdbc.queryForObject(
                "SELECT status FROM merchant_order WHERE id = ?",
                String.class, merchantOrderId);
    }

    private String orderStatus(long orderId) {

        return jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?",
                String.class, orderId);
    }

    private LocalDateTime completedAt(long merchantOrderId) {

        return jdbc.queryForObject(
                "SELECT completed_at FROM merchant_order WHERE id = ?",
                LocalDateTime.class, merchantOrderId);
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

    private int settlementCount(long merchantId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement_record WHERE merchant_id = ?",
                Integer.class, merchantId);
    }

    private int merchantIncomeRecordCount(long userId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM wallet_record "
                        + "WHERE user_id = ? AND record_type = 'MERCHANT_INCOME'",
                Integer.class, userId);
    }

    private int merchantSettlementFlowCount(long orderId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM platform_flow "
                        + "WHERE order_id = ? AND record_type = 'MERCHANT_SETTLEMENT'",
                Integer.class, orderId);
    }

    private int returnRequestCount(long orderItemId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM return_request WHERE order_item_id = ?",
                Integer.class, orderItemId);
    }
}
