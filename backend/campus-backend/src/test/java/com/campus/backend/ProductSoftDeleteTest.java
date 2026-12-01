package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import com.campus.backend.exception.NotFoundException;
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
import com.campus.backend.service.ProductService;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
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

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品软删除测试（S4-5-6-2）
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductSoftDeleteTest {

    private static final String NAME_PREFIX = "S456_";

    private static final String USER_MERCHANT = "s456_merchant";
    private static final String USER_BUYER = "s456_buyer";
    private static final String USER_ADMIN = "s456_admin";

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProductService productService;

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
    private User admin;

    private Long categoryId;

    private String merchantToken;
    private String adminToken;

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
        admin = createUser(USER_ADMIN, "ADMIN");

        merchant = createMerchant(merchantUser.getId());

        merchantToken = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
        adminToken = jwtUtil.generateToken(
                admin.getId(), admin.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 软删除基础行为 ====================

    @Test
    void shouldSoftDeleteAndKeepRelatedRecords() throws Exception {

        Long productId = createProduct("S456_DELETE", "OFF_SALE", 10);
        addImage(productId);
        addAudit(productId, "PENDING");
        addCartItem(productId);

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("商品删除成功"));

        Product deleted = productMapper.selectById(productId);

        assertNotNull(deleted, "软删除后商品记录必须仍存在");
        assertEquals(1, deleted.getDeleted());
        assertNotNull(deleted.getDeletedAt(), "deleted_at 必须被写入");
        assertEquals("OFF_SALE", deleted.getStatus());

        assertEquals(1L, countImages(productId), "图片记录必须保留");
        assertEquals(1L, countAudits(productId), "审核记录必须保留");
        assertEquals(1L, countCartItems(productId), "购物车记录必须保留");
    }

    @Test
    void shouldSoftDeleteProductWithOrderHistory() throws Exception {

        Long productId = createProduct("S456_WITH_ORDER", "OFF_SALE", 10);
        createOrderHistory(productId, "S456_WITH_ORDER");

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product deleted = productMapper.selectById(productId);

        assertEquals(1, deleted.getDeleted());

        OrderItem item = orderItemMapper.selectOne(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getProductId, productId));

        assertNotNull(item, "历史订单明细必须保留");
        assertEquals("S456_WITH_ORDER", item.getProductName(),
                "订单中的商品名称快照不得受影响");
    }

    @Test
    void shouldRejectDuplicateDelete() throws Exception {

        Long productId = createProduct("S456_DUP", "OFF_SALE", 10);

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk());

        LocalDateTime deletedAt = productMapper.selectById(productId)
                .getDeletedAt();

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("商品不存在"));

        Product product = productMapper.selectById(productId);

        assertEquals(1, product.getDeleted());
        assertEquals(deletedAt, product.getDeletedAt(),
                "重复删除不得刷新 deleted_at");
    }

    @Test
    void shouldKeepOnSaleProductUndeletable() throws Exception {

        Long productId = createProduct("S456_ON_SALE", "ON_SALE", 10);

        mockMvc.perform(delete("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("请先将商品下架，再删除商品"));

        Product product = productMapper.selectById(productId);

        assertEquals(0, product.getDeleted());
        assertNull(product.getDeletedAt());
    }

    // ==================== 查询隔离 ====================

    @Test
    void shouldHideDeletedProductFromPublicListAndDetail() throws Exception {

        Long productId = createProduct("S456_PUBLIC_HIDE", "ON_SALE", 10);
        markDeleted(productId);

        mockMvc.perform(get("/products")
                        .param("keyword", "S456_PUBLIC_HIDE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.records").isEmpty());

        mockMvc.perform(get("/products/" + productId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message")
                        .value("商品不存在"));
    }

    @Test
    void shouldHideDeletedProductFromMerchantList() throws Exception {

        Long productId = createProduct("S456_MERCHANT_HIDE",
                "OFF_SALE", 10);
        markDeleted(productId);

        mockMvc.perform(get("/products/my")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name",
                        not(hasItem("S456_MERCHANT_HIDE"))));
    }

    @Test
    void shouldHideDeletedProductFromAdminPendingList() throws Exception {

        Long productId = createProduct("S456_ADMIN_HIDE",
                "PENDING", 10);
        markDeleted(productId);

        mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name",
                        not(hasItem("S456_ADMIN_HIDE"))));

        // 已删除商品不允许继续审核
        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "APPROVED"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("商品不存在"));

        Product product = productMapper.selectById(productId);

        assertEquals("PENDING", product.getStatus());
        assertEquals(0L, countAudits(productId),
                "审核失败不得写入新的审核记录");
    }

    @Test
    void shouldNotModifyOrPutOnSaleDeletedProduct() throws Exception {

        Long productId = createProduct("S456_IMMUTABLE",
                "OFF_SALE", 10);
        markDeleted(productId);

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType("application/json")
                        .content(validProductJson()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("商品不存在"));

        mockMvc.perform(put("/products/" + productId + "/on-sale")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("商品不存在"));

        Product product = productMapper.selectById(productId);

        assertEquals("OFF_SALE", product.getStatus(),
                "已删除商品不得被重新上架");
        assertEquals(1, product.getDeleted());
    }

    // ==================== 并发 ====================

    @Test
    void shouldNeverBeDeletedAndOnSaleSimultaneously() throws Exception {

        ExecutorService pool = Executors.newFixedThreadPool(2);

        try {
            for (int i = 0; i < 8; i++) {

                Long productId = createProduct(
                        "S456_RACE_" + i, "OFF_SALE", 10);

                CyclicBarrier barrier = new CyclicBarrier(2);

                Callable<Void> deleteTask = () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        productService.deleteProduct(
                                merchantToken, productId);
                    } catch (RuntimeException ignored) {
                        // 并发竞争失败属于预期结果
                    }
                    return null;
                };

                Callable<Void> onSaleTask = () -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        productService.putOnSale(
                                merchantToken, productId);
                    } catch (RuntimeException ignored) {
                        // 并发竞争失败属于预期结果
                    }
                    return null;
                };

                Future<Void> first = pool.submit(deleteTask);
                Future<Void> second = pool.submit(onSaleTask);

                first.get(15, TimeUnit.SECONDS);
                second.get(15, TimeUnit.SECONDS);

                Product product = productMapper.selectById(productId);

                boolean invalid = product.getDeleted() != null
                        && product.getDeleted() == 1
                        && "ON_SALE".equals(product.getStatus());

                assertTrue(!invalid,
                        "不允许出现已删除且状态为 ON_SALE 的商品");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ==================== 正常流程不受影响 ====================

    @Test
    void shouldKeepNormalProductOperationsWorking() throws Exception {

        Long productId = createProduct("S456_NORMAL", "ON_SALE", 10);
        addImage(productId);

        mockMvc.perform(get("/products")
                        .param("keyword", "S456_NORMAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].product.name")
                        .value("S456_NORMAL"))
                .andExpect(jsonPath("$.data.records[0].imageUrls.length()")
                        .value(1));

        mockMvc.perform(get("/products/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.product.id")
                        .value(productId.intValue()));

        mockMvc.perform(get("/products/my")
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name",
                        hasItem("S456_NORMAL")));
    }

    // ==================== 测试辅助 ====================

    private Long createProduct(
            String name, String productStatus, int stock) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-6-2 软删除测试商品");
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
        image.setImageUrl("https://example.com/s456/" + productId + ".png");
        image.setSortOrder(0);

        productImageMapper.insert(image);
    }

    private void addAudit(Long productId, String auditStatus) {

        ProductAudit audit = new ProductAudit();
        audit.setProductId(productId);
        audit.setAuditStatus(auditStatus);
        audit.setAuditRemark("S4-5-6-2 测试审核记录");
        audit.setCreatedAt(LocalDateTime.now());

        productAuditMapper.insert(audit);
    }

    private void addCartItem(Long productId) {

        CartItem item = new CartItem();
        item.setUserId(buyer.getId());
        item.setProductId(productId);
        item.setQuantity(1);
        item.setSelected(1);
        item.setCreatedAt(LocalDateTime.now());

        cartItemMapper.insert(item);
    }

    private void markDeleted(Long productId) {

        Product product = new Product();
        product.setId(productId);
        product.setDeleted(1);
        product.setDeletedAt(LocalDateTime.now());

        productMapper.updateById(product);
    }

    private void createOrderHistory(Long productId, String name) {

        Order order = new Order();
        order.setOrderNo("S456" + System.nanoTime());
        order.setUserId(buyer.getId());
        order.setTotalAmount(new BigDecimal("99.00"));
        order.setStatus("COMPLETED");
        order.setCreatedAt(LocalDateTime.now());
        orderMapper.insert(order);

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(order.getId());
        merchantOrder.setMerchantId(merchant.getId());
        merchantOrder.setSubOrderNo("S456SUB" + System.nanoTime());
        merchantOrder.setTotalAmount(new BigDecimal("99.00"));
        merchantOrder.setStatus("COMPLETED");
        merchantOrder.setCreatedAt(LocalDateTime.now());
        merchantOrderMapper.insert(merchantOrder);

        OrderItem item = new OrderItem();
        item.setMerchantOrderId(merchantOrder.getId());
        item.setProductId(productId);
        item.setProductName(name);
        item.setPrice(new BigDecimal("99.00"));
        item.setQuantity(1);
        item.setAmount(new BigDecimal("99.00"));
        item.setCreatedAt(LocalDateTime.now());
        orderItemMapper.insert(item);
    }

    private String validProductJson() {
        return "{"
                + "\"categoryId\":" + categoryId + ","
                + "\"name\":\"S456_IMMUTABLE_RENAMED\","
                + "\"description\":\"修改测试\","
                + "\"price\":88.00,"
                + "\"stock\":5,"
                + "\"conditionLevel\":\"九成新\","
                + "\"negotiable\":1,"
                + "\"imageUrls\":[\"https://example.com/s456/x.png\"]"
                + "}";
    }

    private long countImages(Long productId) {
        return productImageMapper.selectCount(
                new LambdaQueryWrapper<ProductImage>()
                        .eq(ProductImage::getProductId, productId));
    }

    private long countAudits(Long productId) {
        return productAuditMapper.selectCount(
                new LambdaQueryWrapper<ProductAudit>()
                        .eq(ProductAudit::getProductId, productId));
    }

    private long countCartItems(Long productId) {
        return cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getProductId, productId));
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-6-2 测试用户");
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
        merchant.setShopName("S456 测试店铺");
        merchant.setShopDescription("S4-5-6-2 软删除测试商家");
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

        List<Product> products = productMapper.selectList(
                new LambdaQueryWrapper<Product>()
                        .likeRight(Product::getName, NAME_PREFIX));

        if (!products.isEmpty()) {

            List<Long> productIds = new ArrayList<>();

            for (Product product : products) {
                productIds.add(product.getId());
            }

            List<OrderItem> orderItems = orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getProductId, productIds));

            List<Long> merchantOrderIds = new ArrayList<>();
            List<Long> orderIds = new ArrayList<>();

            for (OrderItem item : orderItems) {
                merchantOrderIds.add(item.getMerchantOrderId());
            }

            // 必须先删除订单明细，再删除子订单和订单
            orderItemMapper.delete(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getProductId, productIds));

            if (!merchantOrderIds.isEmpty()) {

                List<MerchantOrder> merchantOrders =
                        merchantOrderMapper.selectBatchIds(merchantOrderIds);

                for (MerchantOrder merchantOrder : merchantOrders) {
                    orderIds.add(merchantOrder.getOrderId());
                }

                merchantOrderMapper.deleteBatchIds(merchantOrderIds);
            }

            if (!orderIds.isEmpty()) {
                orderMapper.deleteBatchIds(orderIds);
            }

            cartItemMapper.delete(
                    new LambdaQueryWrapper<CartItem>()
                            .in(CartItem::getProductId, productIds));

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
                                        USER_BUYER, USER_ADMIN)));

        if (!users.isEmpty()) {

            List<Long> userIds = new ArrayList<>();

            for (User user : users) {
                userIds.add(user.getId());
            }

            merchantMapper.delete(
                    new LambdaQueryWrapper<Merchant>()
                            .in(Merchant::getUserId, userIds));

            userMapper.deleteBatchIds(userIds);
        }
    }
}
