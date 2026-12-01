package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品软删除后的历史订单、销量、库存恢复与结算回归测试（S4-5-6-5）
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class SoftDeletedProductHistoryTest {

    private static final String NAME_PREFIX = "S465_";
    private static final String ORDER_PREFIX = "S465ORD";

    private static final String USER_MERCHANT = "s465_merchant";
    private static final String USER_BUYER = "s465_buyer";

    private static final long PLATFORM_ACCOUNT_ID = 1L;

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private ProductImageMapper productImageMapper;

    @Autowired
    private ProductAuditMapper productAuditMapper;

    @Autowired
    private CartItemMapper cartItemMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private SettlementRecordMapper settlementRecordMapper;

    @Autowired
    private WalletMapper walletMapper;

    @Autowired
    private WalletRecordMapper walletRecordMapper;

    @Autowired
    private PlatformAccountMapper platformAccountMapper;

    @Autowired
    private PlatformFlowMapper platformFlowMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private Merchant merchant;
    private User merchantUser;
    private User buyer;

    private Long categoryId;

    private String buyerToken;

    private BigDecimal platformBalanceBeforeTest;

    @BeforeEach
    void setUp() {

        // 执行任何业务 SQL 前复核连接库，防止误连开发库
        TestDatabaseGuard.verify(dataSource);

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        platformBalanceBeforeTest = account == null
                ? null
                : account.getBalance();

        cleanTestData();

        Category category = categoryMapper.selectOne(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)
                        .orderByAsc(Category::getId)
                        .last("LIMIT 1"));

        assertNotNull(category, "测试需要至少一个启用状态商品分类");
        categoryId = category.getId();

        merchantUser = createUser(USER_MERCHANT);
        buyer = createUser(USER_BUYER);

        merchant = createMerchant(merchantUser.getId());

        buyerToken = jwtUtil.generateToken(
                buyer.getId(), buyer.getUsername());
    }

    @AfterEach
    void tearDown() {

        cleanTestData();
        restorePlatformBalance();
    }

    // ==================== 场景 A：历史订单 ====================

    @Test
    void shouldQueryHistoricalOrderSnapshotAfterProductDeleted()
            throws Exception {

        Long productId = createProduct("S465_SNAPSHOT", 5, 0);
        addImage(productId);

        Long orderId = createOrder("100.00", "PAID");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PAID");
        Long orderItemId = createOrderItem(
                merchantOrderId, productId, "S465_SNAPSHOT",
                "100.00", 2, "200.00");

        markDeleted(productId);

        mockMvc.perform(get("/orders/" + orderId)
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.orderNo")
                        .value(org.hamcrest.Matchers.startsWith(ORDER_PREFIX)))
                .andExpect(jsonPath(
                        "$.data.merchantOrders[0].items[0].productName")
                        .value("S465_SNAPSHOT"))
                .andExpect(jsonPath(
                        "$.data.merchantOrders[0].items[0].price")
                        .value(100.00))
                .andExpect(jsonPath(
                        "$.data.merchantOrders[0].items[0].quantity")
                        .value(2))
                .andExpect(jsonPath(
                        "$.data.merchantOrders[0].items[0].amount")
                        .value(200.00))
                .andExpect(jsonPath(
                        "$.data.merchantOrders[0].items[0].imageUrl")
                        .value("https://example.com/s465/"
                                + productId + ".png"));

        OrderItem item = orderItemMapper.selectById(orderItemId);

        assertEquals("S465_SNAPSHOT", item.getProductName(),
                "商品名称快照不得变化");
        assertEquals(0, new BigDecimal("100.00")
                .compareTo(item.getPrice()), "价格快照不得变化");
        assertEquals(2, item.getQuantity());
        assertEquals(0, new BigDecimal("200.00")
                .compareTo(item.getAmount()), "金额快照不得变化");
    }

    @Test
    void shouldNotReopenDeletedProductForPurchase() throws Exception {

        Long productId = createProduct("S465_NOT_BUYABLE", 5, 0);
        markDeleted(productId);

        mockMvc.perform(get("/products")
                        .param("keyword", "S465_NOT_BUYABLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品已删除，无法加入购物车"));
    }

    // ==================== 场景 B：库存恢复与销量 ====================

    @Test
    void shouldRestoreStockForDeletedProductOnCancel() throws Exception {

        // 原库存 5，下单 2 件后剩余 3
        Long productId = createProduct("S465_RESTORE", 3, 0);

        Long orderId = createOrder("100.00", "PENDING");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PENDING");
        createOrderItem(merchantOrderId, productId,
                "S465_RESTORE", "50.00", 2, "100.00");

        markDeleted(productId);

        mockMvc.perform(put("/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product restored = productMapper.selectById(productId);

        assertEquals(5, restored.getStock(),
                "已删除商品的库存恢复不应被 deleted=1 阻断");
        assertEquals(1, restored.getDeleted(),
                "库存恢复不得解除软删除");

        // 重复取消不得重复恢复库存
        mockMvc.perform(put("/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest());

        assertEquals(5, productMapper.selectById(productId).getStock(),
                "重复取消不得重复恢复库存");
    }

    @Test
    void shouldIncreaseSalesForDeletedProductOnPay() throws Exception {

        Long productId = createProduct("S465_SALES", 10, 0);

        Long orderId = createOrder("100.00", "PENDING");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PENDING");
        createOrderItem(merchantOrderId, productId,
                "S465_SALES", "50.00", 2, "100.00");

        createWallet(buyer.getId(), "200.00");

        markDeleted(productId);

        BigDecimal platformBefore = platformBalance();

        mockMvc.perform(put("/orders/" + orderId + "/pay")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product product = productMapper.selectById(productId);

        assertEquals(2, product.getSales(),
                "销量更新不应被 deleted=1 阻断");
        assertEquals(1, product.getDeleted());

        assertEquals(0, new BigDecimal("100.00").compareTo(
                walletMapper.selectOne(
                        new LambdaQueryWrapper<Wallet>()
                                .eq(Wallet::getUserId, buyer.getId()))
                        .getBalance()));

        assertEquals(0, new BigDecimal("100.00").compareTo(
                platformBalance().subtract(platformBefore)),
                "支付金额应进入平台账户");
    }

    // ==================== 场景 C：结算 ====================

    @Test
    void shouldSettlePaidOrderOfDeletedProduct() throws Exception {

        Long productId = createProduct("S465_SETTLE", 5, 0);

        Long orderId = createOrder("100.00", "PAID");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PAID");
        Long orderItemId = createOrderItem(
                merchantOrderId, productId,
                "S465_SETTLE", "100.00", 1, "100.00");

        markDeleted(productId);

        setPlatformBalance(new BigDecimal("100.00"));

        mockMvc.perform(put("/merchant-orders/" + merchantOrderId
                        + "/confirm-receipt")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        MerchantOrder completed =
                merchantOrderMapper.selectById(merchantOrderId);
        assertEquals("COMPLETED", completed.getStatus());

        assertEquals("COMPLETED",
                orderMapper.selectById(orderId).getStatus());

        List<SettlementRecord> records = settlementRecordMapper.selectList(
                new LambdaQueryWrapper<SettlementRecord>()
                        .eq(SettlementRecord::getOrderItemId, orderItemId));

        assertEquals(1, records.size(), "每个订单明细只生成一条结算记录");

        SettlementRecord record = records.get(0);

        assertEquals(0, new BigDecimal("100.00")
                .compareTo(record.getTotalAmount()));
        assertEquals(0, new BigDecimal("0.05")
                .compareTo(record.getFeeRate()), "手续费率快照不得变化");
        assertEquals(0, new BigDecimal("5.00")
                .compareTo(record.getFeeAmount()));
        assertEquals(0, new BigDecimal("95.00")
                .compareTo(record.getSellerAmount()));
        assertEquals("SETTLED", record.getStatus());

        Wallet wallet = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, merchantUser.getId()));

        assertEquals(0, new BigDecimal("95.00")
                .compareTo(wallet.getBalance()), "商家钱包入账金额应为 95.00");

        assertEquals(0, new BigDecimal("5.00")
                .compareTo(platformBalance()),
                "平台账户最终余额应为手续费 5.00");

        List<PlatformFlow> flows = platformFlowMapper.selectList(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId)
                        .eq(PlatformFlow::getRecordType,
                                "MERCHANT_SETTLEMENT"));

        assertEquals(1, flows.size());
        assertEquals(0, new BigDecimal("-95.00")
                .compareTo(flows.get(0).getAmount()));
        assertEquals(0, new BigDecimal("100.00")
                .compareTo(flows.get(0).getBalanceBefore()));
        assertEquals(0, new BigDecimal("5.00")
                .compareTo(flows.get(0).getBalanceAfter()));
        assertEquals(record.getId(),
                flows.get(0).getSettlementRecordId());
    }

    @Test
    void shouldNotSettleTwiceWhenConfirmingRepeatedly() throws Exception {

        Long productId = createProduct("S465_DOUBLE_SETTLE", 5, 0);

        Long orderId = createOrder("100.00", "PAID");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PAID");
        Long orderItemId = createOrderItem(
                merchantOrderId, productId,
                "S465_DOUBLE_SETTLE", "100.00", 1, "100.00");

        markDeleted(productId);
        setPlatformBalance(new BigDecimal("100.00"));

        mockMvc.perform(put("/merchant-orders/" + merchantOrderId
                        + "/confirm-receipt")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        mockMvc.perform(put("/merchant-orders/" + merchantOrderId
                        + "/confirm-receipt")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("该订单已确认收货，请勿重复确认"));

        assertEquals(1L, settlementRecordMapper.selectCount(
                new LambdaQueryWrapper<SettlementRecord>()
                        .eq(SettlementRecord::getOrderItemId, orderItemId)));

        assertEquals(0, new BigDecimal("95.00").compareTo(
                walletMapper.selectOne(
                        new LambdaQueryWrapper<Wallet>()
                                .eq(Wallet::getUserId, merchantUser.getId()))
                        .getBalance()), "钱包不得重复入账");

        assertEquals(0, new BigDecimal("5.00")
                .compareTo(platformBalance()), "平台余额不得重复变动");

        assertEquals(1L, platformFlowMapper.selectCount(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId)
                        .eq(PlatformFlow::getRecordType,
                                "MERCHANT_SETTLEMENT")));
    }

    @Test
    void shouldRollbackSettlementAtomicallyWhenPlatformInsufficient()
            throws Exception {

        Long productId = createProduct("S465_ROLLBACK", 5, 0);

        Long orderId = createOrder("100.00", "PAID");
        Long merchantOrderId = createMerchantOrder(
                orderId, "100.00", "PAID");
        Long orderItemId = createOrderItem(
                merchantOrderId, productId,
                "S465_ROLLBACK", "100.00", 1, "100.00");

        markDeleted(productId);
        setPlatformBalance(BigDecimal.ZERO);

        mockMvc.perform(put("/merchant-orders/" + merchantOrderId
                        + "/confirm-receipt")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest());

        assertEquals("PAID",
                merchantOrderMapper.selectById(merchantOrderId).getStatus(),
                "结算失败时确认收货必须回滚");
        assertEquals("PAID",
                orderMapper.selectById(orderId).getStatus());

        assertEquals(0L, settlementRecordMapper.selectCount(
                new LambdaQueryWrapper<SettlementRecord>()
                        .eq(SettlementRecord::getOrderItemId, orderItemId)));

        assertEquals(0L, walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getUserId, merchantUser.getId())));

        assertEquals(0, BigDecimal.ZERO.compareTo(platformBalance()),
                "平台账户余额不得变化");
    }

    // ==================== 测试辅助 ====================

    private BigDecimal platformBalance() {

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        return account == null || account.getBalance() == null
                ? BigDecimal.ZERO
                : account.getBalance();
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

    private Long createProduct(String name, int stock, int sales) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-6-5 历史业务回归测试商品");
        product.setPrice(new BigDecimal("100.00"));
        product.setStock(stock);
        product.setSales(sales);
        product.setConditionLevel("九成新");
        product.setNegotiable(1);
        product.setStatus("ON_SALE");
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product.getId();
    }

    private void addImage(Long productId) {

        ProductImage image = new ProductImage();
        image.setProductId(productId);
        image.setImageUrl("https://example.com/s465/" + productId + ".png");
        image.setSortOrder(0);

        productImageMapper.insert(image);
    }

    private void markDeleted(Long productId) {

        Product product = new Product();
        product.setId(productId);
        product.setDeleted(1);
        product.setDeletedAt(LocalDateTime.now());
        product.setStatus("OFF_SALE");

        productMapper.updateById(product);
    }

    private Long createOrder(String totalAmount, String orderStatus) {

        Order order = new Order();
        order.setOrderNo(ORDER_PREFIX + System.nanoTime());
        order.setUserId(buyer.getId());
        order.setTotalAmount(new BigDecimal(totalAmount));
        order.setStatus(orderStatus);
        order.setCreatedAt(LocalDateTime.now());

        orderMapper.insert(order);

        return order.getId();
    }

    private Long createMerchantOrder(
            Long orderId, String totalAmount, String orderStatus) {

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(orderId);
        merchantOrder.setMerchantId(merchant.getId());
        merchantOrder.setSubOrderNo(
                "S465SUB" + System.nanoTime());
        merchantOrder.setTotalAmount(new BigDecimal(totalAmount));
        merchantOrder.setStatus(orderStatus);
        merchantOrder.setCreatedAt(LocalDateTime.now());

        merchantOrderMapper.insert(merchantOrder);

        return merchantOrder.getId();
    }

    private Long createOrderItem(
            Long merchantOrderId,
            Long productId,
            String productName,
            String price,
            int quantity,
            String amount) {

        OrderItem item = new OrderItem();
        item.setMerchantOrderId(merchantOrderId);
        item.setProductId(productId);
        item.setProductName(productName);
        item.setPrice(new BigDecimal(price));
        item.setQuantity(quantity);
        item.setAmount(new BigDecimal(amount));
        item.setCreatedAt(LocalDateTime.now());

        orderItemMapper.insert(item);

        return item.getId();
    }

    private void createWallet(Long userId, String balance) {

        Wallet wallet = new Wallet();
        wallet.setUserId(userId);
        wallet.setBalance(new BigDecimal(balance));

        walletMapper.insert(wallet);
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-6-5 测试用户");
        user.setPhone("13700000000");
        user.setEmail(username + "@test.com");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId) {

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setShopName("S465 测试店铺");
        merchant.setShopDescription("S4-5-6-5 历史业务回归测试商家");
        merchant.setIdCardImage("https://example.com/id.png");
        merchant.setBusinessLicenseImage("https://example.com/license.png");
        merchant.setLevel(1);
        merchant.setFeeRate(new BigDecimal("0.05"));
        merchant.setSatisfactionRate(new BigDecimal("100.00"));
        merchant.setCreatedAt(LocalDateTime.now());
        merchant.setAuditStatus("APPROVED");

        merchantMapper.insert(merchant);

        return merchant;
    }

    private void cleanTestData() {

        List<Long> userIds = testUserIds();
        List<Long> orderIds = new ArrayList<>();

        for (Order order : orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .likeRight(Order::getOrderNo, ORDER_PREFIX))) {
            orderIds.add(order.getId());
        }

        List<Long> merchantOrderIds = new ArrayList<>();
        List<Long> orderItemIds = new ArrayList<>();

        if (!orderIds.isEmpty()) {

            for (MerchantOrder merchantOrder : merchantOrderMapper.selectList(
                    new LambdaQueryWrapper<MerchantOrder>()
                            .in(MerchantOrder::getOrderId, orderIds))) {
                merchantOrderIds.add(merchantOrder.getId());
            }
        }

        if (!merchantOrderIds.isEmpty()) {

            for (OrderItem item : orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getMerchantOrderId,
                                    merchantOrderIds))) {
                orderItemIds.add(item.getId());
            }
        }

        // 按外键顺序清理资金与订单数据
        if (!orderIds.isEmpty()) {
            platformFlowMapper.delete(
                    new LambdaQueryWrapper<PlatformFlow>()
                            .in(PlatformFlow::getOrderId, orderIds));
        }

        if (!orderItemIds.isEmpty()) {
            settlementRecordMapper.delete(
                    new LambdaQueryWrapper<SettlementRecord>()
                            .in(SettlementRecord::getOrderItemId,
                                    orderItemIds));
        }

        if (!userIds.isEmpty()) {
            walletRecordMapper.delete(
                    new LambdaQueryWrapper<WalletRecord>()
                            .in(WalletRecord::getUserId, userIds));

            walletMapper.delete(
                    new LambdaQueryWrapper<Wallet>()
                            .in(Wallet::getUserId, userIds));

            cartItemMapper.delete(
                    new LambdaQueryWrapper<CartItem>()
                            .in(CartItem::getUserId, userIds));
        }

        if (!orderItemIds.isEmpty()) {
            orderItemMapper.deleteBatchIds(orderItemIds);
        }

        if (!merchantOrderIds.isEmpty()) {
            merchantOrderMapper.deleteBatchIds(merchantOrderIds);
        }

        if (!orderIds.isEmpty()) {
            orderMapper.deleteBatchIds(orderIds);
        }

        List<Product> products = productMapper.selectList(
                new LambdaQueryWrapper<Product>()
                        .likeRight(Product::getName, NAME_PREFIX));

        if (!products.isEmpty()) {

            List<Long> productIds = new ArrayList<>();

            for (Product product : products) {
                productIds.add(product.getId());
            }

            productImageMapper.delete(
                    new LambdaQueryWrapper<ProductImage>()
                            .in(ProductImage::getProductId, productIds));

            productAuditMapper.delete(
                    new LambdaQueryWrapper<ProductAudit>()
                            .in(ProductAudit::getProductId, productIds));

            productMapper.deleteBatchIds(productIds);
        }

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_MERCHANT, USER_BUYER)));

        if (!users.isEmpty()) {

            List<Long> ids = new ArrayList<>();

            for (User user : users) {
                ids.add(user.getId());
            }

            merchantMapper.delete(
                    new LambdaQueryWrapper<Merchant>()
                            .in(Merchant::getUserId, ids));

            userMapper.deleteBatchIds(ids);
        }
    }

    private List<Long> testUserIds() {

        List<Long> userIds = new ArrayList<>();

        for (User user : userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_MERCHANT, USER_BUYER)))) {
            userIds.add(user.getId());
        }

        for (Merchant testMerchant : merchantMapper.selectList(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getShopName, "S465 测试店铺"))) {
            if (!userIds.contains(testMerchant.getUserId())) {
                userIds.add(testMerchant.getUserId());
            }
        }

        return userIds;
    }
}
