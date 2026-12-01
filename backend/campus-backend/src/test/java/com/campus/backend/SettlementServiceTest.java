
package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.ReceiptConfirmResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.service.MerchantOrderService;
import com.campus.backend.service.SettlementService;
import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 结算核心流程集成测试
 * 使用独立测试数据，测试结束后按外键顺序清理并恢复平台账户余额
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class SettlementServiceTest {

    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private MerchantOrderService merchantOrderService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private WalletMapper walletMapper;

    @Autowired
    private WalletRecordMapper walletRecordMapper;

    @Autowired
    private SettlementRecordMapper settlementRecordMapper;

    @Autowired
    private PlatformAccountMapper platformAccountMapper;

    @Autowired
    private PlatformFlowMapper platformFlowMapper;

    private BigDecimal originalPlatformBalance;

    private final List<Fixture> fixtures = new ArrayList<>();

    @BeforeEach
    void capturePlatformBalance() {

        // 执行任何业务 SQL 前复核连接库，防止误连开发库
        TestDatabaseGuard.verify(dataSource);

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        originalPlatformBalance = account.getBalance();
    }

    @AfterEach
    void cleanup() {

        for (Fixture fixture : fixtures) {
            cleanupFixture(fixture);
        }

        fixtures.clear();

        platformAccountMapper.update(
                null,
                new LambdaUpdateWrapper<PlatformAccount>()
                        .eq(PlatformAccount::getId, PLATFORM_ACCOUNT_ID)
                        .set(PlatformAccount::getBalance, originalPlatformBalance)
        );
    }

    // 1. 单商品正常结算
    @Test
    void settlesSingleItemCorrectly() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("100.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        settlementService.settleMerchantOrder(merchantOrder.getId());

        List<SettlementRecord> records = settlementRecords(merchantOrder);
        assertEquals(1, records.size());

        SettlementRecord record = records.get(0);
        assertEquals("SETTLED", record.getStatus());
        assertMoney("100.00", record.getTotalAmount());
        assertMoney("0.0010", record.getFeeRate());
        assertMoney("0.10", record.getFeeAmount());
        assertMoney("99.90", record.getSellerAmount());
        assertNotNull(record.getSettledAt());
        assertNotNull(record.getCreatedAt());

        Wallet wallet = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, fixture.merchantUser.getId())
        );
        assertNotNull(wallet);
        assertMoney("99.90", wallet.getBalance());

        List<WalletRecord> walletRecords = walletRecords(fixture.merchantUser.getId());
        assertEquals(1, walletRecords.size());
        assertEquals("MERCHANT_INCOME", walletRecords.get(0).getRecordType());
        assertEquals("MERCHANT-INCOME-" + merchantOrder.getId(),
                walletRecords.get(0).getBusinessNo());
        assertMoney("99.90", walletRecords.get(0).getAmount());
        assertEquals(fixture.order.getId(), walletRecords.get(0).getOrderId());

        assertMoney("0.10", platformBalance());

        List<PlatformFlow> flows = platformFlows(fixture.order.getId());
        assertEquals(1, flows.size());
        assertMoney("-99.90", flows.get(0).getAmount());
        assertMoney("100.00", flows.get(0).getBalanceBefore());
        assertMoney("0.10", flows.get(0).getBalanceAfter());
        assertEquals("MERCHANT_SETTLEMENT", flows.get(0).getRecordType());
        assertEquals(record.getId(), flows.get(0).getSettlementRecordId());
    }

    // 2 & 3. 多商品逐条计算佣金，验证舍入与余额连续
    @Test
    void settlesMultipleItemsWithRounding() {

        Fixture fixture = createFixture(new BigDecimal("0.0050"));
        setPlatformBalance(new BigDecimal("133.33"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("0.01"), 1, null);
        addItem(fixture, merchantOrder, new BigDecimal("33.33"), 1, null);
        addItem(fixture, merchantOrder, new BigDecimal("99.99"), 1, null);

        merchantOrder.setTotalAmount(new BigDecimal("133.33"));
        merchantOrderMapper.updateById(merchantOrder);

        settlementService.settleMerchantOrder(merchantOrder.getId());

        List<SettlementRecord> records = settlementRecords(merchantOrder);
        assertEquals(3, records.size());

        assertMoney("0.00", records.get(0).getFeeAmount());
        assertMoney("0.01", records.get(0).getSellerAmount());
        assertMoney("0.17", records.get(1).getFeeAmount());
        assertMoney("33.16", records.get(1).getSellerAmount());
        assertMoney("0.50", records.get(2).getFeeAmount());
        assertMoney("99.49", records.get(2).getSellerAmount());

        Wallet wallet = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, fixture.merchantUser.getId())
        );
        assertMoney("132.66", wallet.getBalance());

        List<WalletRecord> walletRecords = walletRecords(fixture.merchantUser.getId());
        assertEquals(1, walletRecords.size());
        assertMoney("132.66", walletRecords.get(0).getAmount());

        List<PlatformFlow> flows = platformFlows(fixture.order.getId());
        assertEquals(3, flows.size());
        assertMoney("133.33", flows.get(0).getBalanceBefore());
        assertMoney("133.32", flows.get(0).getBalanceAfter());
        assertMoney("133.32", flows.get(1).getBalanceBefore());
        assertMoney("100.16", flows.get(1).getBalanceAfter());
        assertMoney("100.16", flows.get(2).getBalanceBefore());
        assertMoney("0.67", flows.get(2).getBalanceAfter());

        assertMoney("0.67", platformBalance());
    }

    // 4. 费率无效时整体回滚
    @Test
    void invalidFeeRateRollsBack() {

        Fixture fixture = createFixture(new BigDecimal("1.5000"));
        setPlatformBalance(new BigDecimal("100.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        assertThrows(IllegalArgumentException.class,
                () -> settlementService.settleMerchantOrder(merchantOrder.getId()));

        assertNoSettlement(merchantOrder, fixture, "100.00");
    }

    // 5. 金额快照异常时整体回滚
    @Test
    void amountMismatchRollsBack() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("100.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1,
                new BigDecimal("90.00"));

        assertThrows(IllegalArgumentException.class,
                () -> settlementService.settleMerchantOrder(merchantOrder.getId()));

        assertNoSettlement(merchantOrder, fixture, "100.00");
    }

    // 6. 平台余额不足时整体回滚
    @Test
    void platformBalanceInsufficientRollsBack() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("0.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        assertThrows(IllegalArgumentException.class,
                () -> settlementService.settleMerchantOrder(merchantOrder.getId()));

        assertNoSettlement(merchantOrder, fixture, "0.00");
        assertMoney("0.00", platformBalance());

        Wallet wallet = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, fixture.merchantUser.getId())
        );
        assertNull(wallet);
    }

    // 7. 重复结算按幂等规则直接返回，不重复扣款/发放/释放
    @Test
    void duplicateSettlementRollsBack() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("200.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        settlementService.settleMerchantOrder(merchantOrder.getId());

        // 同一子订单已存在结算记录时服务端幂等返回，不抛异常、不产生第二条记录
        settlementService.settleMerchantOrder(merchantOrder.getId());

        assertEquals(1, settlementRecords(merchantOrder).size());
        assertEquals(1, walletRecords(fixture.merchantUser.getId()).size());
        assertEquals(1, platformFlows(fixture.order.getId()).size());
        assertMoney("100.10", platformBalance());

        Wallet wallet = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, fixture.merchantUser.getId())
        );
        assertMoney("99.90", wallet.getBalance());
    }

    // 8. 多商家子订单独立结算
    @Test
    void twoSubOrdersSettleIndependently() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("150.00"));

        Merchant merchantB = createMerchant(new BigDecimal("0.0010"));
        addMerchantToFixture(fixture, merchantB);

        MerchantOrder orderA = fixture.merchantOrder;
        addItem(fixture, orderA, new BigDecimal("100.00"), 1, null);

        MerchantOrder orderB = addSubOrder(fixture, merchantB,
                new BigDecimal("50.00"));
        addItem(fixture, orderB, new BigDecimal("50.00"), 1, null);

        settlementService.settleMerchantOrder(orderA.getId());

        assertEquals(1, settlementRecords(orderA).size());
        assertEquals(0, settlementRecords(orderB).size());
        assertMoney("50.10", platformBalance());

        settlementService.settleMerchantOrder(orderB.getId());

        assertEquals(1, settlementRecords(orderB).size());
        assertMoney("0.15", platformBalance());
    }

    // 9. 确认收货触发结算并完成父订单，重复确认不重复结算
    @Test
    void confirmReceiptSettlesAndCompletesParentOrder() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("100.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        String token = jwtUtil.generateToken(
                fixture.buyer.getId(),
                fixture.buyer.getUsername()
        );

        ReceiptConfirmResponse response =
                merchantOrderService.confirmReceipt(token, merchantOrder.getId());

        assertEquals("COMPLETED", response.getMerchantOrderStatus());
        assertEquals("COMPLETED", response.getOrderStatus());

        Order order = orderMapper.selectById(fixture.order.getId());
        assertEquals("COMPLETED", order.getStatus());
        assertNotNull(order.getCompletedAt());

        assertEquals(1, settlementRecords(merchantOrder).size());
        assertEquals(1, walletRecords(fixture.merchantUser.getId()).size());
        assertMoney("0.10", platformBalance());

        assertThrows(IllegalArgumentException.class,
                () -> merchantOrderService.confirmReceipt(token, merchantOrder.getId()));

        assertEquals(1, settlementRecords(merchantOrder).size());
        assertEquals(1, walletRecords(fixture.merchantUser.getId()).size());
        assertMoney("0.10", platformBalance());
    }

    // 10. 同一子订单并发确认，只有一个成功
    @Test
    void concurrentConfirmSettlesOnlyOnce() throws Exception {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("100.00"));

        MerchantOrder merchantOrder = fixture.merchantOrder;
        addItem(fixture, merchantOrder, new BigDecimal("100.00"), 1, null);

        String token = jwtUtil.generateToken(
                fixture.buyer.getId(),
                fixture.buyer.getUsername()
        );

        Long merchantOrderId = merchantOrder.getId();

        AtomicInteger success = new AtomicInteger();
        AtomicInteger failure = new AtomicInteger();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {

            List<Future<?>> futures = new ArrayList<>();

            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    try {
                        start.await();
                        merchantOrderService.confirmReceipt(token, merchantOrderId);
                        success.incrementAndGet();
                    } catch (IllegalArgumentException e) {
                        failure.incrementAndGet();
                    } catch (Exception e) {
                        failure.incrementAndGet();
                    }
                    return null;
                }));
            }

            start.countDown();

            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }

        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, success.get());
        assertEquals(1, failure.get());

        assertEquals(1, settlementRecords(merchantOrder).size());
        assertEquals(1, walletRecords(fixture.merchantUser.getId()).size());
        assertEquals(1, platformFlows(fixture.order.getId()).size());
        assertMoney("0.10", platformBalance());
    }

    // 11. 父订单只在全部子订单完成后完成
    @Test
    void parentOrderCompletesAfterAllSubOrders() {

        Fixture fixture = createFixture(new BigDecimal("0.0010"));
        setPlatformBalance(new BigDecimal("150.00"));

        Merchant merchantB = createMerchant(new BigDecimal("0.0010"));
        addMerchantToFixture(fixture, merchantB);

        MerchantOrder orderA = fixture.merchantOrder;
        addItem(fixture, orderA, new BigDecimal("100.00"), 1, null);

        MerchantOrder orderB = addSubOrder(fixture, merchantB,
                new BigDecimal("50.00"));
        addItem(fixture, orderB, new BigDecimal("50.00"), 1, null);

        String token = jwtUtil.generateToken(
                fixture.buyer.getId(),
                fixture.buyer.getUsername()
        );

        ReceiptConfirmResponse first =
                merchantOrderService.confirmReceipt(token, orderA.getId());

        assertEquals("PAID", first.getOrderStatus());
        assertEquals("PAID", orderMapper.selectById(fixture.order.getId()).getStatus());
        assertEquals(0, settlementRecords(orderB).size());

        ReceiptConfirmResponse second =
                merchantOrderService.confirmReceipt(token, orderB.getId());

        assertEquals("COMPLETED", second.getOrderStatus());
        assertEquals("COMPLETED",
                orderMapper.selectById(fixture.order.getId()).getStatus());
        assertEquals(1, settlementRecords(orderA).size());
        assertEquals(1, settlementRecords(orderB).size());
        assertMoney("0.15", platformBalance());
    }

    // ---------- 辅助方法 ----------

    private static class Fixture {
        User buyer;
        User merchantUser;
        Merchant merchant;
        Product product;
        Order order;
        MerchantOrder merchantOrder;
        final List<Long> userIds = new ArrayList<>();
        final List<Long> merchantIds = new ArrayList<>();
        final List<Long> productIds = new ArrayList<>();
        final List<Long> orderIds = new ArrayList<>();
        final List<Long> merchantOrderIds = new ArrayList<>();
        final List<Long> orderItemIds = new ArrayList<>();
    }

    private Fixture createFixture(BigDecimal feeRate) {

        Fixture fixture = new Fixture();
        String suffix = String.valueOf(System.nanoTime());

        User buyer = createUser("s3buyer" + suffix);
        fixture.buyer = buyer;
        fixture.userIds.add(buyer.getId());

        User merchantUser = createUser("s3seller" + suffix);
        fixture.merchantUser = merchantUser;
        fixture.userIds.add(merchantUser.getId());

        Merchant merchant = createMerchantFor(merchantUser, feeRate);
        fixture.merchant = merchant;
        fixture.merchantIds.add(merchant.getId());

        Product product = createProduct(merchant, suffix);
        fixture.product = product;
        fixture.productIds.add(product.getId());

        Order order = new Order();
        order.setOrderNo("S3" + suffix);
        order.setUserId(buyer.getId());
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setStatus("PAID");
        order.setCreatedAt(LocalDateTime.now());
        order.setPaidAt(LocalDateTime.now());
        orderMapper.insert(order);
        fixture.order = order;
        fixture.orderIds.add(order.getId());

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(order.getId());
        merchantOrder.setMerchantId(merchant.getId());
        merchantOrder.setSubOrderNo("S3SUB" + suffix);
        merchantOrder.setTotalAmount(new BigDecimal("100.00"));
        merchantOrder.setStatus("PAID");
        merchantOrder.setCreatedAt(LocalDateTime.now());
        merchantOrderMapper.insert(merchantOrder);
        fixture.merchantOrder = merchantOrder;
        fixture.merchantOrderIds.add(merchantOrder.getId());

        fixtures.add(fixture);

        return fixture;
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword("test-only");
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(BigDecimal feeRate) {

        String suffix = String.valueOf(System.nanoTime());
        User merchantUser = createUser("s3seller" + suffix);
        Merchant merchant = createMerchantFor(merchantUser, feeRate);

        Fixture holder = fixtures.get(fixtures.size() - 1);
        holder.userIds.add(merchantUser.getId());

        return merchant;
    }

    private Merchant createMerchantFor(User user, BigDecimal feeRate) {

        Merchant merchant = new Merchant();
        merchant.setUserId(user.getId());
        merchant.setShopName("结算测试店铺" + user.getId());
        merchant.setLevel(1);
        merchant.setFeeRate(feeRate);
        merchant.setSatisfactionRate(new BigDecimal("0.00"));
        merchant.setAuditStatus("APPROVED");
        merchant.setCreatedAt(LocalDateTime.now());
        merchantMapper.insert(merchant);

        return merchant;
    }

    private void addMerchantToFixture(Fixture fixture, Merchant merchant) {
        fixture.merchantIds.add(merchant.getId());
    }

    private Product createProduct(Merchant merchant, String suffix) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setName("结算测试商品" + suffix);
        product.setPrice(new BigDecimal("10.00"));
        product.setStock(10);
        product.setSales(0);
        product.setNegotiable(0);
        product.setStatus("ON_SALE");
        product.setCreatedAt(LocalDateTime.now());
        productMapper.insert(product);

        return product;
    }

    private MerchantOrder addSubOrder(
            Fixture fixture,
            Merchant merchant,
            BigDecimal totalAmount) {

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(fixture.order.getId());
        merchantOrder.setMerchantId(merchant.getId());
        merchantOrder.setSubOrderNo("S3SUB" + System.nanoTime());
        merchantOrder.setTotalAmount(totalAmount);
        merchantOrder.setStatus("PAID");
        merchantOrder.setCreatedAt(LocalDateTime.now());
        merchantOrderMapper.insert(merchantOrder);
        fixture.merchantOrderIds.add(merchantOrder.getId());

        return merchantOrder;
    }

    private OrderItem addItem(
            Fixture fixture,
            MerchantOrder merchantOrder,
            BigDecimal price,
            int quantity,
            BigDecimal amountOverride) {

        BigDecimal amount = amountOverride;

        if (amount == null) {
            amount = price.multiply(BigDecimal.valueOf(quantity));
        }

        OrderItem orderItem = new OrderItem();
        orderItem.setMerchantOrderId(merchantOrder.getId());
        orderItem.setProductId(fixture.product.getId());
        orderItem.setProductName("结算测试商品");
        orderItem.setPrice(price);
        orderItem.setQuantity(quantity);
        orderItem.setAmount(amount);
        orderItemMapper.insert(orderItem);
        fixture.orderItemIds.add(orderItem.getId());

        return orderItem;
    }

    private void setPlatformBalance(BigDecimal balance) {

        platformAccountMapper.update(
                null,
                new LambdaUpdateWrapper<PlatformAccount>()
                        .eq(PlatformAccount::getId, PLATFORM_ACCOUNT_ID)
                        .set(PlatformAccount::getBalance, balance)
        );
    }

    private BigDecimal platformBalance() {
        return platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID).getBalance();
    }

    private List<SettlementRecord> settlementRecords(MerchantOrder merchantOrder) {

        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getMerchantOrderId, merchantOrder.getId())
        );

        if (items.isEmpty()) {
            return new ArrayList<>();
        }

        List<Long> itemIds = new ArrayList<>();

        for (OrderItem item : items) {
            itemIds.add(item.getId());
        }

        return settlementRecordMapper.selectList(
                new LambdaQueryWrapper<SettlementRecord>()
                        .in(SettlementRecord::getOrderItemId, itemIds)
                        .orderByAsc(SettlementRecord::getOrderItemId)
        );
    }

    private List<WalletRecord> walletRecords(Long userId) {

        return walletRecordMapper.selectList(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getUserId, userId)
        );
    }

    private List<PlatformFlow> platformFlows(Long orderId) {

        return platformFlowMapper.selectList(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId)
                        .orderByAsc(PlatformFlow::getId)
        );
    }

    private void assertNoSettlement(
            MerchantOrder merchantOrder,
            Fixture fixture,
            String expectedPlatformBalance) {

        assertEquals(0, settlementRecords(merchantOrder).size());
        assertEquals(0, walletRecords(fixture.merchantUser.getId()).size());
        assertEquals(0, platformFlows(fixture.order.getId()).size());
        assertMoney(expectedPlatformBalance, platformBalance());
    }

    private void assertMoney(String expected, BigDecimal actual) {

        assertNotNull(actual);
        assertTrue(new BigDecimal(expected).compareTo(actual) == 0,
                "期望金额 " + expected + "，实际 " + actual);
    }

    private void cleanupFixture(Fixture fixture) {

        if (!fixture.orderIds.isEmpty()) {
            platformFlowMapper.delete(
                    new LambdaQueryWrapper<PlatformFlow>()
                            .in(PlatformFlow::getOrderId, fixture.orderIds)
            );
        }

        if (!fixture.merchantIds.isEmpty()) {
            settlementRecordMapper.delete(
                    new LambdaQueryWrapper<SettlementRecord>()
                            .in(SettlementRecord::getMerchantId, fixture.merchantIds)
            );
        }

        if (!fixture.userIds.isEmpty()) {
            walletRecordMapper.delete(
                    new LambdaQueryWrapper<WalletRecord>()
                            .in(WalletRecord::getUserId, fixture.userIds)
            );
            walletMapper.delete(
                    new LambdaQueryWrapper<Wallet>()
                            .in(Wallet::getUserId, fixture.userIds)
            );
        }

        if (!fixture.merchantOrderIds.isEmpty()) {
            orderItemMapper.delete(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getMerchantOrderId, fixture.merchantOrderIds)
            );
            merchantOrderMapper.deleteBatchIds(fixture.merchantOrderIds);
        }

        if (!fixture.orderIds.isEmpty()) {
            orderMapper.deleteBatchIds(fixture.orderIds);
        }

        if (!fixture.productIds.isEmpty()) {
            productMapper.deleteBatchIds(fixture.productIds);
        }

        if (!fixture.merchantIds.isEmpty()) {
            merchantMapper.deleteBatchIds(fixture.merchantIds);
        }

        if (!fixture.userIds.isEmpty()) {
            userMapper.deleteBatchIds(fixture.userIds);
        }
    }
}
