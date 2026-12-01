package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.OrderPayResponse;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * S5-8-16 订单支付安全专项测试。
 *
 * <p>只连接 campus_second_hand_test，每个测试方法使用独立前缀
 * {@code S5816_TEST_} 的测试数据，测试结束后按本次创建的 ID 清理，
 * 不触碰其他测试或种子数据。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class OrderPaymentSafetyTest {

    private static final String PREFIX = "S5816_TEST_";

    private static final long PLATFORM_ACCOUNT_ID = 1L;

    private static final String RECORD_TYPE_PAY = "PAY";

    private static final String FLOW_TYPE_ORDER_PAYMENT = "ORDER_PAYMENT";

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrderService orderService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private CategoryMapper categoryMapper;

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
    private PlatformAccountMapper platformAccountMapper;

    @Autowired
    private PlatformFlowMapper platformFlowMapper;

    private BigDecimal platformBalanceBeforeTest;

    private User buyer;
    private User merchantUser;
    private Merchant merchant;
    private Product product;
    private Order order;
    private MerchantOrder merchantOrder;
    private OrderItem orderItem;
    private Wallet buyerWallet;

    @BeforeEach
    void setUp() {

        // 任何业务 SQL 之前复核实际连接库
        TestDatabaseGuard.verify(dataSource);

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        assertNotNull(account, "测试库缺少 platform_account.id=1");
        platformBalanceBeforeTest = account.getBalance();
        assertEquals(0, ZERO.compareTo(platformBalanceBeforeTest),
                "平台账户初始余额必须为 0.00");
        setPlatformBalance(ZERO);

        String suffix = String.valueOf(System.nanoTime());

        buyer = createUser(PREFIX + "buyer_" + suffix);
        merchantUser = createUser(PREFIX + "merchant_" + suffix);
        merchant = createMerchant(
                merchantUser.getId(), PREFIX + "shop_" + suffix);
        product = createProduct(PREFIX + "product_" + suffix);
        order = createOrder(new BigDecimal("100.00"));
        merchantOrder = createMerchantOrder(
                order.getId(), new BigDecimal("100.00"));
        orderItem = createOrderItem(
                merchantOrder.getId(), product.getId(),
                new BigDecimal("100.00"), 1,
                new BigDecimal("100.00"));
        buyerWallet = createWallet(buyer.getId(), new BigDecimal("500.00"));
    }

    @AfterEach
    void tearDown() {

        cleanupFixture();
        restorePlatformBalance();
    }

    // ==================== 场景 A：10 线程并发支付 ====================

    @Test
    void concurrentPayOnlySucceedsOnce() throws Exception {

        final String token = tokenOf(buyer);
        final int threads = 10;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        int success;
        int rejected;
        int error;
        List<String> rejectedMessages = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        try {

            for (int i = 0; i < threads; i++) {

                futures.add(pool.submit(() -> {

                    ready.countDown();

                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "ERROR:InterruptedException";
                    }

                    try {
                        orderService.payOrder(token, order.getId());
                        return "SUCCESS";
                    } catch (IllegalArgumentException e) {
                        return "REJECTED:" + e.getMessage();
                    } catch (Exception e) {
                        return "ERROR:" + e.getClass().getName()
                                + ":" + e.getMessage();
                    }
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS),
                    "并发线程未全部就绪");

            start.countDown();

            success = 0;
            rejected = 0;
            error = 0;

            for (Future<String> future : futures) {

                String result = future.get(60, TimeUnit.SECONDS);

                if ("SUCCESS".equals(result)) {
                    success++;
                } else if (result.startsWith("REJECTED:")) {
                    rejected++;
                    rejectedMessages.add(
                            result.substring("REJECTED:".length()));
                } else {
                    error++;
                    errors.add(result);
                }
            }

        } finally {
            start.countDown();
            pool.shutdownNow();

            if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        }

        assertEquals(1, success, "并发支付只能成功一次");
        assertEquals(9, rejected, "其余请求应为业务拒绝");
        assertEquals(0, error, "不允许出现未预期异常: " + errors);

        for (String message : rejectedMessages) {
            assertTrue(message.contains("请勿重复支付"),
                    "拒绝原因应为重复支付，实际为: " + message);
        }

        Order paidOrder = orderMapper.selectById(order.getId());
        assertEquals("PAID", paidOrder.getStatus(), "订单最终必须是 PAID");
        assertNotNull(paidOrder.getPaidAt(), "支付时间必须写入");

        assertEquals("PAID", merchantOrderMapper
                .selectById(merchantOrder.getId()).getStatus(),
                "子订单必须同步为 PAID");

        Wallet wallet = walletMapper.selectById(buyerWallet.getId());
        assertMoney("400.00", wallet.getBalance(), "买家只能被扣款一次");
        assertTrue(wallet.getBalance().compareTo(ZERO) >= 0,
                "钱包余额不得为负");

        assertEquals(1, walletPayRecordCount(), "PAY 钱包流水只能有一条");
        WalletRecord payRecord = walletPayRecords().get(0);
        assertMoney("-100.00", payRecord.getAmount(), "扣款流水金额必须正确");

        assertEquals(1, platformPaymentFlowCount(),
                "平台入账流水只能有一条");
        PlatformFlow flow = platformPaymentFlow().get(0);
        assertMoney("100.00", flow.getAmount(), "平台入账金额必须正确");
        assertMoney("0.00", flow.getBalanceBefore(), "平台入账前余额必须正确");
        assertMoney("100.00", flow.getBalanceAfter(), "平台入账后余额必须正确");

        assertMoney("100.00", platformBalance(), "平台只能入账一次");
        assertEquals(1, productMapper.selectById(product.getId()).getSales(),
                "商品销量只能增加一次");
    }

    // ==================== 场景 B：余额不足整体回滚 ====================

    @Test
    void insufficientBalanceRollsBackEntirely() {

        setWalletBalance(buyerWallet.getId(), new BigDecimal("50.00"));

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.payOrder(tokenOf(buyer), order.getId()));

        assertTrue(exception.getMessage().contains("余额不足"),
                "应返回余额不足业务错误，实际为: "
                        + exception.getMessage());

        assertEquals("PENDING", orderMapper
                .selectById(order.getId()).getStatus(),
                "主订单必须保持 PENDING");
        assertEquals("PENDING", merchantOrderMapper
                .selectById(merchantOrder.getId()).getStatus(),
                "子订单必须保持 PENDING");

        assertMoney("50.00", walletMapper
                .selectById(buyerWallet.getId()).getBalance(),
                "买家余额不得变化");
        assertEquals(0, walletPayRecordCount(), "不得产生 PAY 流水");
        assertEquals(0, platformPaymentFlowCount(), "不得产生平台入账流水");
        assertMoney("0.00", platformBalance(), "平台余额不得变化");
        assertEquals(0, productMapper.selectById(product.getId()).getSales(),
                "商品销量不得变化");
        assertTrue(walletMapper.selectById(buyerWallet.getId())
                .getBalance().compareTo(ZERO) >= 0, "不得出现负余额");
    }

    // ==================== 场景 C：正常支付资金一致性 ====================

    @Test
    void successfulPayKeepsFundsConsistent() {

        OrderPayResponse response = orderService.payOrder(
                tokenOf(buyer), order.getId());

        assertEquals(order.getId(), response.getOrderId());
        assertEquals("PAID", response.getStatus());
        assertMoney("100.00", response.getPayAmount(),
                "支付金额必须等于订单金额");

        Order paidOrder = orderMapper.selectById(order.getId());
        assertEquals("PAID", paidOrder.getStatus());
        assertMoney("100.00", paidOrder.getTotalAmount(),
                "订单金额必须与扣款金额一致");

        assertEquals("PAID", merchantOrderMapper
                .selectById(merchantOrder.getId()).getStatus(),
                "主订单与子订单状态必须一致");

        assertMoney("400.00", walletMapper
                .selectById(buyerWallet.getId()).getBalance(),
                "钱包余额 = 500.00 - 100.00");

        assertEquals(1, walletPayRecordCount());
        WalletRecord payRecord = walletPayRecords().get(0);
        assertMoney("-100.00", payRecord.getAmount(),
                "钱包扣款流水必须与支付金额一致");
        assertEquals(order.getId(), payRecord.getOrderId(),
                "钱包流水必须关联订单");

        assertEquals(1, platformPaymentFlowCount());
        PlatformFlow flow = platformPaymentFlow().get(0);
        assertMoney("100.00", flow.getAmount(),
                "平台入账必须与订单金额一致");
        assertMoney("0.00", flow.getBalanceBefore());
        assertMoney("100.00", flow.getBalanceAfter());
        assertMoney("100.00", platformBalance(),
                "平台余额必须等于入账金额");

        assertEquals(1, productMapper.selectById(product.getId()).getSales(),
                "商品销量必须等于已支付数量");

        // 资金核对：初始钱包 500.00 - 扣款 100.00 + 平台 100.00 守恒
        BigDecimal walletDelta = new BigDecimal("500.00")
                .subtract(walletMapper.selectById(buyerWallet.getId())
                        .getBalance());
        assertMoney("100.00", walletDelta, "钱包扣减金额必须正确");
        assertMoney(walletDelta.toPlainString(), platformBalance(),
                "买家扣款必须等于平台入账");
    }

    // ==================== 场景 D：重复支付请求 ====================

    @Test
    void repeatedPayRequestIsRejected() {

        String token = tokenOf(buyer);

        orderService.payOrder(token, order.getId());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.payOrder(token, order.getId()));

        assertTrue(exception.getMessage().contains("已支付"),
                "重复支付应被业务拒绝，实际为: "
                        + exception.getMessage());

        assertEquals("PAID", orderMapper
                .selectById(order.getId()).getStatus(),
                "订单状态必须保持 PAID");
        assertMoney("400.00", walletMapper
                .selectById(buyerWallet.getId()).getBalance(),
                "不得再次扣款");
        assertMoney("100.00", platformBalance(), "平台不得再次入账");
        assertEquals(1, walletPayRecordCount(), "不得产生第二条 PAY 流水");
        assertEquals(1, platformPaymentFlowCount(),
                "不得产生第二条平台入账流水");
        assertEquals(1, productMapper.selectById(product.getId()).getSales(),
                "商品销量不得重复增加");
    }

    // ==================== 测试数据准备 ====================

    private String tokenOf(User user) {
        return jwtUtil.generateToken(user.getId(), user.getUsername());
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode(UUID.randomUUID().toString()));
        user.setRealName("S5-8-16 支付安全测试用户");
        user.setPhone("13900000000");
        user.setEmail(username + "@test.local");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId, String shopName) {

        Merchant created = new Merchant();
        created.setUserId(userId);
        created.setShopName(shopName);
        created.setShopDescription("S5-8-16 支付安全测试商家");
        created.setIdCardImage("https://example.com/s5816/id.png");
        created.setBusinessLicenseImage(
                "https://example.com/s5816/license.png");
        created.setLevel(1);
        created.setFeeRate(new BigDecimal("0.0500"));
        created.setSatisfactionRate(new BigDecimal("100.00"));
        created.setAuditStatus("APPROVED");
        created.setCreatedAt(LocalDateTime.now());

        merchantMapper.insert(created);

        return created;
    }

    private Product createProduct(String name) {

        Product created = new Product();
        created.setMerchantId(merchant.getId());
        created.setCategoryId(firstEnabledCategoryId());
        created.setName(name);
        created.setDescription("S5-8-16 支付安全测试商品");
        created.setPrice(new BigDecimal("100.00"));
        created.setStock(10);
        created.setSales(0);
        created.setConditionLevel("九成新");
        created.setNegotiable(0);
        created.setStatus("ON_SALE");
        created.setCreatedAt(LocalDateTime.now());

        productMapper.insert(created);

        return created;
    }

    private Long firstEnabledCategoryId() {

        List<Category> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)
                        .orderByAsc(Category::getId)
                        .last("LIMIT 1"));

        return categories.isEmpty() ? null : categories.get(0).getId();
    }

    private Order createOrder(BigDecimal totalAmount) {

        Order created = new Order();
        created.setOrderNo(PREFIX + "ORD_" + System.nanoTime());
        created.setUserId(buyer.getId());
        created.setTotalAmount(totalAmount);
        created.setStatus("PENDING");
        created.setCreatedAt(LocalDateTime.now());

        orderMapper.insert(created);

        return created;
    }

    private MerchantOrder createMerchantOrder(
            Long orderId, BigDecimal totalAmount) {

        MerchantOrder created = new MerchantOrder();
        created.setOrderId(orderId);
        created.setMerchantId(merchant.getId());
        created.setSubOrderNo(PREFIX + "SUB_" + System.nanoTime());
        created.setTotalAmount(totalAmount);
        created.setStatus("PENDING");
        created.setCreatedAt(LocalDateTime.now());

        merchantOrderMapper.insert(created);

        return created;
    }

    private OrderItem createOrderItem(
            Long merchantOrderId,
            Long productId,
            BigDecimal price,
            int quantity,
            BigDecimal amount) {

        OrderItem created = new OrderItem();
        created.setMerchantOrderId(merchantOrderId);
        created.setProductId(productId);
        created.setProductName(product.getName());
        created.setPrice(price);
        created.setQuantity(quantity);
        created.setAmount(amount);
        created.setCreatedAt(LocalDateTime.now());

        orderItemMapper.insert(created);

        return created;
    }

    private Wallet createWallet(Long userId, BigDecimal balance) {

        Wallet wallet = new Wallet();
        wallet.setUserId(userId);
        wallet.setBalance(balance);

        walletMapper.insert(wallet);

        return wallet;
    }

    private void setWalletBalance(Long walletId, BigDecimal balance) {

        walletMapper.update(
                null,
                new LambdaUpdateWrapper<Wallet>()
                        .eq(Wallet::getId, walletId)
                        .set(Wallet::getBalance, balance));
    }

    private void setPlatformBalance(BigDecimal balance) {

        platformAccountMapper.update(
                null,
                new LambdaUpdateWrapper<PlatformAccount>()
                        .eq(PlatformAccount::getId, PLATFORM_ACCOUNT_ID)
                        .set(PlatformAccount::getBalance, balance));
    }

    private void restorePlatformBalance() {

        if (platformBalanceBeforeTest != null) {
            setPlatformBalance(platformBalanceBeforeTest);
        }
    }

    private BigDecimal platformBalance() {

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        return account == null ? ZERO : account.getBalance();
    }

    private List<WalletRecord> walletPayRecords() {

        return walletRecordMapper.selectList(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getOrderId, order.getId())
                        .eq(WalletRecord::getRecordType, RECORD_TYPE_PAY));
    }

    private int walletPayRecordCount() {
        return walletPayRecords().size();
    }

    private List<PlatformFlow> platformPaymentFlow() {

        return platformFlowMapper.selectList(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, order.getId())
                        .eq(PlatformFlow::getRecordType,
                                FLOW_TYPE_ORDER_PAYMENT));
    }

    private int platformPaymentFlowCount() {
        return platformPaymentFlow().size();
    }

    private void cleanupFixture() {

        if (order != null) {
            platformFlowMapper.delete(
                    new LambdaQueryWrapper<PlatformFlow>()
                            .eq(PlatformFlow::getOrderId, order.getId()));
        }

        List<Long> userIds = new ArrayList<>();

        if (buyer != null) {
            userIds.add(buyer.getId());
        }

        if (merchantUser != null) {
            userIds.add(merchantUser.getId());
        }

        if (!userIds.isEmpty()) {

            walletRecordMapper.delete(
                    new LambdaQueryWrapper<WalletRecord>()
                            .in(WalletRecord::getUserId, userIds));

            walletMapper.delete(
                    new LambdaQueryWrapper<Wallet>()
                            .in(Wallet::getUserId, userIds));
        }

        if (orderItem != null) {
            orderItemMapper.deleteById(orderItem.getId());
        }

        if (merchantOrder != null) {
            merchantOrderMapper.deleteById(merchantOrder.getId());
        }

        if (order != null) {
            orderMapper.deleteById(order.getId());
        }

        if (product != null) {
            productMapper.deleteById(product.getId());
        }

        if (merchant != null) {
            merchantMapper.deleteById(merchant.getId());
        }

        if (!userIds.isEmpty()) {
            userMapper.deleteBatchIds(userIds);
        }
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertMoney(expected, actual, null);
    }

    private void assertMoney(
            String expected, BigDecimal actual, String message) {

        assertNotNull(actual, message == null ? "金额不能为空" : message);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                message == null
                        ? "金额不一致，期望 " + expected + "，实际 " + actual
                        : message + "：期望 " + expected + "，实际 " + actual);
    }
}
