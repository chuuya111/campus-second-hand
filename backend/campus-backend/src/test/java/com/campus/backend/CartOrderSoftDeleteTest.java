package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.OrderCreateRequest;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.ProductService;
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 已删除商品的购物车展示与购买拦截测试（S4-5-6-3）
 */
@SpringBootTest
@ActiveProfiles("test")
class CartOrderSoftDeleteTest {

    private static final String NAME_PREFIX = "S463_";

    private static final String USER_MERCHANT = "s463_merchant";
    private static final String USER_BUYER = "s463_buyer";
    private static final String USER_BUYER_2 = "s463_buyer2";

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProductService productService;

    @Autowired
    private OrderService orderService;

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
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private Merchant merchant;
    private User merchantUser;
    private User buyer;
    private User buyer2;

    private Long categoryId;

    private String merchantToken;
    private String buyerToken;
    private String buyer2Token;

    @BeforeEach
    void setUp() {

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

        merchantUser = createUser(USER_MERCHANT, "USER");
        buyer = createUser(USER_BUYER, "USER");
        buyer2 = createUser(USER_BUYER_2, "USER");

        merchant = createMerchant(merchantUser.getId());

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

    // ==================== 购物车展示 ====================

    @Test
    void shouldShowNormalProductAsAvailable() throws Exception {

        Long productId = createProduct("S463_NORMAL_SHOW", "ON_SALE", 10);
        addImage(productId);
        addToCart(productId, 1);

        mockMvc.perform(get("/cart")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(1))
                .andExpect(jsonPath("$.data.items[0].available").value(true))
                .andExpect(jsonPath("$.data.items[0].product.id")
                        .value(productId.intValue()))
                .andExpect(jsonPath("$.data.items[0].product.name")
                        .value("S463_NORMAL_SHOW"))
                .andExpect(jsonPath("$.data.items[0].product.imageUrl")
                        .value("https://example.com/s463/"
                                + productId + ".png"));

        mockMvc.perform(get("/cart")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());
    }

    @Test
    void shouldKeepDeletedProductInCartAsUnavailable() throws Exception {

        Long productId = createProduct("S463_DELETED_SHOW",
                "ON_SALE", 10);
        addImage(productId);
        addToCart(productId, 2);

        // 先下架再软删除
        mockMvc.perform(put("/products/" + productId + "/off-sale")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/cart")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(1))
                .andExpect(jsonPath("$.data.items[0].available").value(false))
                .andExpect(jsonPath("$.data.items[0].unavailableReason")
                        .value("商品已删除"))
                .andExpect(jsonPath("$.data.items[0].product.id")
                        .value(productId.intValue()))
                .andExpect(jsonPath("$.data.items[0].product.name")
                        .value("S463_DELETED_SHOW"))
                .andExpect(jsonPath("$.data.items[0].product.imageUrl")
                        .value("https://example.com/s463/"
                                + productId + ".png"))
                .andExpect(jsonPath("$.data.unavailableCount").value(1))
                .andExpect(jsonPath("$.data.selectedAmount").value(0));

        assertEquals(1L, cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId())),
                "软删除后购物车记录必须保留");
    }

    // ==================== 购物车操作 ====================

    @Test
    void shouldRejectAddingDeletedProduct() throws Exception {

        Long productId = createProduct("S463_ADD_DELETED",
                "ON_SALE", 10);
        addToCart(productId, 1);
        markDeleted(productId);

        mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品已删除，无法加入购物车"));
    }

    @Test
    void shouldRejectQuantityUpdateForDeletedProduct() throws Exception {

        Long productId = createProduct("S463_QTY_DELETED",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 1);
        markDeleted(productId);

        mockMvc.perform(put("/cart/items/" + cartItemId)
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品已删除，无法修改数量"));

        CartItem item = cartItemMapper.selectById(cartItemId);

        assertEquals(1, item.getQuantity(), "数量不得被修改");
    }

    @Test
    void shouldUpdateQuantityForNormalProduct() throws Exception {

        Long productId = createProduct("S463_QTY_NORMAL",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 1);

        mockMvc.perform(put("/cart/items/" + cartItemId)
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals(3, cartItemMapper.selectById(cartItemId).getQuantity());
    }

    @Test
    void shouldRejectOperatingOtherUsersCartItem() throws Exception {

        Long productId = createProduct("S463_OTHER_USER",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 1);

        mockMvc.perform(put("/cart/items/" + cartItemId)
                        .header("Authorization", "Bearer " + buyer2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("无权操作他人的购物车商品"));

        assertEquals(1, cartItemMapper.selectById(cartItemId).getQuantity());
    }

    // ==================== 下单拦截 ====================

    @Test
    void shouldRejectOrderForDeletedProduct() throws Exception {

        Long productId = createProduct("S463_ORDER_DELETED",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 1);
        markDeleted(productId);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(cartItemId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品「S463_ORDER_DELETED」已删除，无法下单"));

        assertEquals(0L, countOrders(), "不得创建订单");
        assertEquals(0L, countOrderItemsByProduct(productId));
    }

    @Test
    void shouldRejectOrderWhenProductDeletedAfterCartOpened()
            throws Exception {

        Long productId = createProduct("S463_AFTER_CART",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 1);

        // 用户先打开购物车
        mockMvc.perform(get("/cart")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        // 商家此时下架并删除商品
        mockMvc.perform(put("/products/" + productId + "/off-sale")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk());

        // 提交订单必须失败
        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(cartItemId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S463_AFTER_CART」已删除，无法下单"));

        assertEquals(0L, countOrders());
    }

    @Test
    void shouldNotBypassCheckWithoutCartItemIds() throws Exception {

        Long productId = createProduct("S463_DIRECT",
                "ON_SALE", 10);
        addToCart(productId, 1);
        markDeleted(productId);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S463_DIRECT」已删除，无法下单"));

        assertEquals(0L, countOrders());
    }

    @Test
    void shouldRollbackWholeOrderWhenOneProductDeleted() throws Exception {

        Long firstProduct = createProduct("S463_MULTI_A",
                "ON_SALE", 10);
        Long secondProduct = createProduct("S463_MULTI_B",
                "ON_SALE", 10);

        Long firstCartItem = addToCart(firstProduct, 1);
        Long secondCartItem = addToCart(secondProduct, 1);

        // 打开购物车后再删除其中一件商品
        mockMvc.perform(get("/cart")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        markDeleted(secondProduct);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":["
                                + firstCartItem + ","
                                + secondCartItem + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S463_MULTI_B」已删除，无法下单"));

        assertEquals(0L, countOrders(), "不得留下主订单");
        assertEquals(0L, countMerchantOrders(), "不得留下子订单");
        assertEquals(0L, countOrderItemRows(), "不得留下订单明细");

        // 购物车记录不应被删除
        assertEquals(2L, cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId())));

        Product first = productMapper.selectById(firstProduct);
        assertEquals(10, first.getStock(), "失败订单不得扣减库存");
    }

    @Test
    void shouldCreateOrderNormallyForAvailableProduct() throws Exception {

        Long productId = createProduct("S463_ORDER_OK",
                "ON_SALE", 10);
        Long cartItemId = addToCart(productId, 2);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(cartItemId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalAmount").value(198.00));

        assertEquals(1L, countOrders());
        assertEquals(1L, countOrderItemsByProduct(productId));

        Product product = productMapper.selectById(productId);

        assertEquals(8, product.getStock(), "库存应正常扣减");
        assertEquals(0L, cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId())),
                "下单后购物车记录应被清理");
    }

    // ==================== 并发 ====================

    @Test
    void shouldNeverCreateOrderForDeletedProductConcurrently()
            throws Exception {

        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            for (int i = 0; i < 6; i++) {

                Long productId = createProduct(
                        "S463_RACE_" + i, "ON_SALE", 10);
                Long cartItemId = addToCart(productId, 1);

                CyclicBarrier barrier = new CyclicBarrier(2);

                Callable<Void> orderTask = () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        OrderCreateRequest request = new OrderCreateRequest();
                        request.setCartItemIds(List.of(cartItemId));
                        orderService.createOrder(buyerToken, request);
                    } catch (RuntimeException ignored) {
                        // 并发竞争失败属于预期结果
                    }
                    return null;
                };

                Callable<Void> deleteTask = () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        productService.takeOffSale(
                                merchantToken, productId);
                        productService.deleteProduct(
                                merchantToken, productId);
                    } catch (RuntimeException ignored) {
                        // 并发竞争失败属于预期结果
                    }
                    return null;
                };

                Future<Void> first = pool.submit(orderTask);
                Future<Void> second = pool.submit(deleteTask);

                first.get(20, TimeUnit.SECONDS);
                second.get(20, TimeUnit.SECONDS);

                Product product = productMapper.selectById(productId);

                boolean deleted = product.getDeleted() != null
                        && product.getDeleted() == 1;

                if (deleted) {
                    assertEquals(0L, countOrderItemsByProduct(productId),
                            "已删除商品不得产生订单明细");
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 测试辅助 ====================

    private Long createProduct(
            String name, String productStatus, int stock) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-6-3 购物车测试商品");
        product.setPrice(new BigDecimal("99.00"));
        product.setStock(stock);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(1);
        product.setStatus(productStatus);
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product.getId();
    }

    private void addImage(Long productId) {

        ProductImage image = new ProductImage();
        image.setProductId(productId);
        image.setImageUrl("https://example.com/s463/" + productId + ".png");
        image.setSortOrder(0);

        productImageMapper.insert(image);
    }

    private Long addToCart(Long productId, int quantity) throws Exception {

        MvcResult result = mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk())
                .andReturn();

        return ((Number) JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.id")).longValue();
    }

    private String orderJson(Long cartItemId) {
        return "{\"cartItemIds\":[" + cartItemId + "]}";
    }

    private void markDeleted(Long productId) {

        Product product = new Product();
        product.setId(productId);
        product.setDeleted(1);
        product.setDeletedAt(LocalDateTime.now());

        productMapper.updateById(product);
    }

    private long countOrders() {

        return orderMapper.selectCount(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, testUserIds()));
    }

    private long countMerchantOrders() {

        List<Long> orderIds = new ArrayList<>();

        for (Order order : orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, testUserIds()))) {
            orderIds.add(order.getId());
        }

        if (orderIds.isEmpty()) {
            return 0L;
        }

        return merchantOrderMapper.selectCount(
                new LambdaQueryWrapper<MerchantOrder>()
                        .in(MerchantOrder::getOrderId, orderIds));
    }

    private long countOrderItemRows() {

        List<Long> orderIds = new ArrayList<>();

        for (Order order : orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, testUserIds()))) {
            orderIds.add(order.getId());
        }

        if (orderIds.isEmpty()) {
            return 0L;
        }

        List<Long> merchantOrderIds = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrderMapper.selectList(
                new LambdaQueryWrapper<MerchantOrder>()
                        .in(MerchantOrder::getOrderId, orderIds))) {
            merchantOrderIds.add(merchantOrder.getId());
        }

        if (merchantOrderIds.isEmpty()) {
            return 0L;
        }

        return orderItemMapper.selectCount(
                new LambdaQueryWrapper<OrderItem>()
                        .in(OrderItem::getMerchantOrderId, merchantOrderIds));
    }

    private long countOrderItemsByProduct(Long productId) {

        return orderItemMapper.selectCount(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getProductId, productId));
    }

    private List<Long> testUserIds() {

        List<Long> userIds = new ArrayList<>();

        for (User user : userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_MERCHANT,
                                        USER_BUYER, USER_BUYER_2)))) {
            userIds.add(user.getId());
        }

        if (userIds.isEmpty()) {
            userIds.add(-1L);
        }

        return userIds;
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-6-3 测试用户");
        user.setPhone("13700000000");
        user.setEmail(username + "@test.com");
        user.setRole(role);
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId) {

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setShopName("S463 测试店铺");
        merchant.setShopDescription("S4-5-6-3 购物车测试商家");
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

        // 按外键顺序清理订单数据
        List<Long> orderIds = new ArrayList<>();

        for (Order order : orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, userIds))) {
            orderIds.add(order.getId());
        }

        if (!orderIds.isEmpty()) {

            List<Long> merchantOrderIds = new ArrayList<>();

            for (MerchantOrder merchantOrder : merchantOrderMapper.selectList(
                    new LambdaQueryWrapper<MerchantOrder>()
                            .in(MerchantOrder::getOrderId, orderIds))) {
                merchantOrderIds.add(merchantOrder.getId());
            }

            if (!merchantOrderIds.isEmpty()) {
                orderItemMapper.delete(
                        new LambdaQueryWrapper<OrderItem>()
                                .in(OrderItem::getMerchantOrderId,
                                        merchantOrderIds));

                merchantOrderMapper.deleteBatchIds(merchantOrderIds);
            }

            orderMapper.deleteBatchIds(orderIds);
        }

        cartItemMapper.delete(
                new LambdaQueryWrapper<CartItem>()
                        .in(CartItem::getUserId, userIds));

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
                                List.of(USER_MERCHANT,
                                        USER_BUYER, USER_BUYER_2)));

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
}
