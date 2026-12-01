package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.PointsRecord;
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
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.PointsRecordMapper;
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
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S12 买家移除订单（软删除）回归测试。
 *
 * <p>覆盖：本人已取消且从未支付订单可移除、普通列表隐藏、已移除筛选、
 * 他人订单/待支付/已支付/已完成/已退款/存在资金流水订单不可移除、
 * 移除不改变订单快照与库存/钱包/积分/结算数据、商家仍可查询原订单。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class OrderBuyerRemoveTest {

    private static final String NAME_PREFIX = "S612_";
    private static final String ORDER_PREFIX = "S612ORD";

    private static final String USER_MERCHANT = "s612_merchant";
    private static final String USER_BUYER = "s612_buyer";
    private static final String USER_BUYER_2 = "s612_buyer2";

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
    private PlatformFlowMapper platformFlowMapper;

    @Autowired
    private PointsRecordMapper pointsRecordMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private Merchant merchant;
    private User merchantUser;
    private User buyer;
    private User buyer2;

    private Long categoryId;
    private Long productId;

    private String merchantToken;
    private String buyerToken;
    private String buyer2Token;

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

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
        buyer2 = createUser(USER_BUYER_2);

        merchant = createMerchant(merchantUser.getId());

        productId = createProduct("S612_ORDER_PRODUCT", 10);

        merchantToken = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
        buyerToken = jwtUtil.generateToken(
                buyer.getId(), buyer.getUsername());
        buyer2Token = jwtUtil.generateToken(
                buyer2.getId(), buyer2.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 核心：可移除与列表表现 ====================

    @Test
    void shouldRemoveOwnCancelledUnpaidOrderAndHideFromNormalList()
            throws Exception {

        createWallet(buyer.getId(), "100.00");

        Long orderId = createAndCancelOrder(2);

        Order before = orderMapper.selectById(orderId);

        assertNotNull(before);
        assertEquals("CANCELLED", before.getStatus());
        assertNull(before.getPaidAt());
        assertEquals(0, before.getBuyerRemoved());

        String orderNo = before.getOrderNo();
        BigDecimal totalAmount = before.getTotalAmount();
        LocalDateTime createdAt = before.getCreatedAt();
        Integer stockAfterCancel = productMapper.selectById(productId).getStock();

        List<OrderItem> itemsBefore = orderItemsOf(orderId);
        assertEquals(1, itemsBefore.size(), "取消订单后订单明细必须保留");
        OrderItem itemBefore = itemsBefore.get(0);

        long walletRecordsBefore = countWalletRecords(orderId);
        long platformFlowsBefore = countPlatformFlows(orderId);
        long pointsBefore = countPointsRecords(buyer.getId());
        long settlementsBefore = countSettlementRecords(orderId);
        BigDecimal walletBalanceBefore = walletMapper.selectOne(
                new LambdaQueryWrapper<Wallet>()
                        .eq(Wallet::getUserId, buyer.getId())).getBalance();

        // 普通列表可见
        mockMvc.perform(get("/orders")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].orderId")
                        .value(orderId.intValue()));

        // 移除订单
        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("订单已移除"));

        // 订单仍物理存在，仅增加买家侧移除标记
        Order after = orderMapper.selectById(orderId);

        assertNotNull(after, "严禁物理删除订单");
        assertEquals(1, after.getBuyerRemoved(), "买家移除标记应为 1");
        assertNotNull(after.getBuyerRemovedAt(), "应记录移除时间");
        assertEquals("CANCELLED", after.getStatus(), "订单状态不得改变");
        assertEquals(orderNo, after.getOrderNo(), "订单号不得改变");
        assertEquals(0, totalAmount.compareTo(after.getTotalAmount()),
                "订单金额不得改变");
        assertEquals(createdAt, after.getCreatedAt(), "创建时间不得改变");
        assertNull(after.getPaidAt(), "支付时间不得改变");

        // 订单明细快照完整保留
        List<OrderItem> itemsAfter = orderItemsOf(orderId);

        assertEquals(1, itemsAfter.size(), "严禁物理删除订单明细");
        assertEquals(itemBefore.getProductName(), itemsAfter.get(0).getProductName());
        assertEquals(0, itemBefore.getPrice().compareTo(itemsAfter.get(0).getPrice()));
        assertEquals(itemBefore.getQuantity(), itemsAfter.get(0).getQuantity());
        assertEquals(0, itemBefore.getAmount().compareTo(itemsAfter.get(0).getAmount()));

        // 普通列表不再显示，已移除筛选可见
        mockMvc.perform(get("/orders")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(get("/orders")
                        .param("removed", "true")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].orderId")
                        .value(orderId.intValue()));

        // 商家仍可查询原订单
        mockMvc.perform(get("/merchant/orders")
                        .param("status", "CANCELLED")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        // 买家仍可通过详情查看自己的历史订单
        mockMvc.perform(get("/orders/" + orderId)
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.merchantOrders[0].items[0].productName")
                        .value("S612_ORDER_PRODUCT"));

        // 库存、钱包、积分、资金流水与结算不受影响
        assertEquals(stockAfterCancel,
                productMapper.selectById(productId).getStock(),
                "移除订单不得改变库存");
        assertEquals(walletBalanceBefore,
                walletMapper.selectOne(
                        new LambdaQueryWrapper<Wallet>()
                                .eq(Wallet::getUserId, buyer.getId())).getBalance(),
                "移除订单不得改变钱包余额");
        assertEquals(walletRecordsBefore, countWalletRecords(orderId),
                "移除订单不得新增钱包流水");
        assertEquals(platformFlowsBefore, countPlatformFlows(orderId),
                "移除订单不得新增平台流水");
        assertEquals(pointsBefore, countPointsRecords(buyer.getId()),
                "移除订单不得改变积分流水");
        assertEquals(settlementsBefore, countSettlementRecords(orderId),
                "移除订单不得改变结算记录");
    }

    @Test
    void shouldRejectRemovingOtherUsersOrder() throws Exception {

        Long orderId = createAndCancelOrder(1);

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyer2Token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权操作该订单"));

        Order order = orderMapper.selectById(orderId);

        assertEquals(0, order.getBuyerRemoved(), "他人订单不得被移除");
    }

    @Test
    void shouldRejectRemovingOrderWithoutLogin() throws Exception {

        Long orderId = createAndCancelOrder(1);

        mockMvc.perform(put("/orders/" + orderId + "/remove"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请提供有效的登录凭证"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    // ==================== 状态与支付记录校验 ====================

    @Test
    void shouldRejectRemovingPendingOrder() throws Exception {

        Long orderId = createOrder(STATUS_PENDING, null);

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单尚未取消，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingPaidOrder() throws Exception {

        Long orderId = createOrder("PAID", LocalDateTime.now());

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单已支付，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingCompletedOrder() throws Exception {

        Long orderId = createOrder("COMPLETED", LocalDateTime.now());

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单已支付，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingRefundedOrder() throws Exception {

        Long orderId = createOrder("REFUNDED", LocalDateTime.now());

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单已退款，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingCancelledOrderThatWasPaid() throws Exception {

        Long orderId = createOrder("CANCELLED", LocalDateTime.now());

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单已支付，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingOrderWithWalletRecord() throws Exception {

        Long orderId = createOrder("CANCELLED", null);

        WalletRecord record = new WalletRecord();
        record.setUserId(buyer.getId());
        record.setOrderId(orderId);
        record.setAmount(new BigDecimal("50.00"));
        record.setRecordType("PAY");
        record.setBusinessNo("S612_WR_" + System.nanoTime());
        record.setDescription("S12 测试钱包流水");
        walletRecordMapper.insert(record);

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单存在资金流水，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    @Test
    void shouldRejectRemovingOrderWithPlatformFlow() throws Exception {

        Long orderId = createOrder("CANCELLED", null);

        PlatformFlow flow = new PlatformFlow();
        flow.setPlatformAccountId(PLATFORM_ACCOUNT_ID);
        flow.setOrderId(orderId);
        flow.setAmount(new BigDecimal("50.00"));
        flow.setRecordType("ORDER_PAYMENT");
        flow.setBalanceBefore(BigDecimal.ZERO);
        flow.setBalanceAfter(new BigDecimal("50.00"));
        flow.setDescription("S12 测试平台流水");
        platformFlowMapper.insert(flow);

        mockMvc.perform(put("/orders/" + orderId + "/remove")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("订单存在资金流水，不能移除"));

        assertEquals(0, orderMapper.selectById(orderId).getBuyerRemoved());
    }

    // ==================== 测试辅助 ====================

    private static final String STATUS_PENDING = "PENDING";

    private Long createAndCancelOrder(int quantity) throws Exception {

        MvcResult result = mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk())
                .andReturn();

        Long orderId = ((Number) JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.orderId")).longValue();

        mockMvc.perform(put("/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        return orderId;
    }

    private Long createOrder(String status, LocalDateTime paidAt) {

        Order order = new Order();
        order.setOrderNo(ORDER_PREFIX + System.nanoTime());
        order.setUserId(buyer.getId());
        order.setTotalAmount(new BigDecimal("50.00"));
        order.setStatus(status);
        order.setCreatedAt(LocalDateTime.now());
        order.setPaidAt(paidAt);

        orderMapper.insert(order);

        return order.getId();
    }

    private List<OrderItem> orderItemsOf(Long orderId) {

        List<Long> merchantOrderIds = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrderMapper.selectList(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, orderId))) {
            merchantOrderIds.add(merchantOrder.getId());
        }

        if (merchantOrderIds.isEmpty()) {
            return new ArrayList<>();
        }

        return orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .in(OrderItem::getMerchantOrderId, merchantOrderIds));
    }

    private long countWalletRecords(Long orderId) {

        return walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getOrderId, orderId));
    }

    private long countPlatformFlows(Long orderId) {

        return platformFlowMapper.selectCount(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId));
    }

    private long countPointsRecords(Long userId) {

        return pointsRecordMapper.selectCount(
                new LambdaQueryWrapper<PointsRecord>()
                        .eq(PointsRecord::getUserId, userId));
    }

    private long countSettlementRecords(Long orderId) {

        List<OrderItem> items = orderItemsOf(orderId);

        if (items.isEmpty()) {
            return 0L;
        }

        List<Long> itemIds = new ArrayList<>();

        for (OrderItem item : items) {
            itemIds.add(item.getId());
        }

        return settlementRecordMapper.selectCount(
                new LambdaQueryWrapper<SettlementRecord>()
                        .in(SettlementRecord::getOrderItemId, itemIds));
    }

    private Long createProduct(String name, int stock) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S12 买家移除订单测试商品");
        product.setPrice(new BigDecimal("50.00"));
        product.setStock(stock);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus("ON_SALE");
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product.getId();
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
        user.setRealName("S12 测试用户");
        user.setPhone("13700000000");
        user.setEmail(username + "@test.com");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId) {

        Merchant testMerchant = new Merchant();
        testMerchant.setUserId(userId);
        testMerchant.setShopName("S612 测试店铺");
        testMerchant.setShopDescription("S12 买家移除订单测试商家");
        testMerchant.setIdCardImage("https://example.com/id.png");
        testMerchant.setBusinessLicenseImage("https://example.com/license.png");
        testMerchant.setLevel(1);
        testMerchant.setFeeRate(new BigDecimal("0.05"));
        testMerchant.setSatisfactionRate(new BigDecimal("100.00"));
        testMerchant.setCreatedAt(LocalDateTime.now());
        testMerchant.setAuditStatus("APPROVED");

        merchantMapper.insert(testMerchant);

        return testMerchant;
    }

    private void cleanTestData() {

        List<Long> userIds = testUserIds();
        List<Long> orderIds = new ArrayList<>();

        // 立即购买接口生成的订单号不含测试前缀，按测试用户归属一并清理
        LambdaQueryWrapper<Order> orderWrapper =
                new LambdaQueryWrapper<Order>()
                        .likeRight(Order::getOrderNo, ORDER_PREFIX);

        if (userIds.size() > 1 || (userIds.size() == 1 && userIds.get(0) > 0)) {
            orderWrapper.or().in(Order::getUserId, userIds);
        }

        for (Order order : orderMapper.selectList(orderWrapper)) {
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

        if (!orderIds.isEmpty()) {
            platformFlowMapper.delete(
                    new LambdaQueryWrapper<PlatformFlow>()
                            .in(PlatformFlow::getOrderId, orderIds));

            walletRecordMapper.delete(
                    new LambdaQueryWrapper<WalletRecord>()
                            .in(WalletRecord::getOrderId, orderIds));
        }

        if (!orderItemIds.isEmpty()) {
            settlementRecordMapper.delete(
                    new LambdaQueryWrapper<SettlementRecord>()
                            .in(SettlementRecord::getOrderItemId, orderItemIds));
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

            pointsRecordMapper.delete(
                    new LambdaQueryWrapper<PointsRecord>()
                            .in(PointsRecord::getUserId, userIds));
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
                                List.of(USER_MERCHANT, USER_BUYER, USER_BUYER_2)));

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
                                List.of(USER_MERCHANT, USER_BUYER, USER_BUYER_2)))) {
            userIds.add(user.getId());
        }

        if (userIds.isEmpty()) {
            userIds.add(-1L);
        }

        return userIds;
    }
}
