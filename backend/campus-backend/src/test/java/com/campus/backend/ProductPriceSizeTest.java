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
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第七阶段：商品原价（original_price）与尺寸（size）字段扩展测试。
 *
 * <p>覆盖原价与售价关系、金额精度、尺寸边界、编辑保存、旧数据兼容，
 * 以及“下单金额仍取 price，不取 originalPrice”的资金安全约束。</p>
 *
 * <p>只连接 campus_second_hand_test，所有数据使用 S7_ 前缀并在结束后清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class ProductPriceSizeTest {

    private static final String NAME_PREFIX = "S7_PRICE_SIZE_";

    private static final String USER_MERCHANT = "s7_ps_merchant";
    private static final String USER_BUYER = "s7_ps_buyer";

    private static final String VALID_CONDITION = "九成新";

    private static final int MAX_SIZE_LENGTH = 100;

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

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
    private OrderMapper orderMapper;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User merchantUser;
    private User buyerUser;
    private Merchant merchant;

    private Long categoryId;

    private String merchantToken;
    private String buyerToken;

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

        merchantUser = createUser(USER_MERCHANT);
        buyerUser = createUser(USER_BUYER);

        merchant = createMerchant(merchantUser.getId());

        merchantToken = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
        buyerToken = jwtUtil.generateToken(
                buyerUser.getId(), buyerUser.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 1. 原价大于销售价 ====================

    @Test
    void shouldCreateProductWhenOriginalPriceGreaterThanPrice() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "GREATER",
                                "80.00", "120.00", "长 120cm")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.price").value(80.00))
                .andExpect(jsonPath("$.data.originalPrice").value(120.00))
                .andExpect(jsonPath("$.data.size").value("长 120cm"));

        Product saved = selectProduct(NAME_PREFIX + "GREATER");

        assertNotNull(saved);
        assertEquals(0, new BigDecimal("80.00").compareTo(saved.getPrice()));
        assertEquals(0,
                new BigDecimal("120.00").compareTo(saved.getOriginalPrice()));
        assertEquals("长 120cm", saved.getSize());
    }

    // ==================== 2. 原价等于销售价 ====================

    @Test
    void shouldCreateProductWhenOriginalPriceEqualsPrice() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "EQUAL",
                                "99.00", "99.00", "M")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.originalPrice").value(99.00));

        Product saved = selectProduct(NAME_PREFIX + "EQUAL");

        assertNotNull(saved);
        assertEquals(0,
                new BigDecimal("99.00").compareTo(saved.getOriginalPrice()));
    }

    // ==================== 3. 原价小于销售价 ====================

    @Test
    void shouldRejectOriginalPriceLowerThanPrice() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "LOWER",
                                "100.00", "99.99", "M")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品原价不能小于当前销售价格"))
                .andExpect(jsonPath("$.data").value(nullValue()));

        assertEquals(0L, countProducts(NAME_PREFIX + "LOWER"));
    }

    // ==================== 4. 销售价为 0 或负数 ====================

    @Test
    void shouldRejectZeroOrNegativePrice() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "ZERO", "0", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品价格必须大于0"));

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "NEGATIVE", "-1", null, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品价格必须大于0"));

        assertEquals(0L, countProducts(NAME_PREFIX + "ZERO"));
        assertEquals(0L, countProducts(NAME_PREFIX + "NEGATIVE"));
    }

    // ==================== 5. 金额超过两位小数 ====================

    @Test
    void shouldRejectOriginalPriceWithTooManyDecimals() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "SCALE",
                                "10.00", "12.345", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品原价最多保留2位小数"));

        assertEquals(0L, countProducts(NAME_PREFIX + "SCALE"));
    }

    // ==================== 6. 尺寸为空 ====================

    @Test
    void shouldCreateProductWithoutSize() throws Exception {

        // 未传 size 字段
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "NO_SIZE",
                                "50.00", null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.size").value(nullValue()));

        // 纯空白 size 按 null 保存
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "BLANK_SIZE",
                                "50.00", null, "   ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(nullValue()));

        assertNull(selectProduct(NAME_PREFIX + "NO_SIZE").getSize());
        assertNull(selectProduct(NAME_PREFIX + "BLANK_SIZE").getSize());
    }

    // ==================== 7. 尺寸超过 100 字符 ====================

    @Test
    void shouldRejectTooLongSize() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "SIZE_LONG",
                                "50.00", null,
                                "尺".repeat(MAX_SIZE_LENGTH + 1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品尺寸不能超过100个字符"));

        assertEquals(0L, countProducts(NAME_PREFIX + "SIZE_LONG"));
    }

    // ==================== 8. 编辑保存原价与尺寸 ====================

    @Test
    void shouldSaveOriginalPriceAndSizeOnUpdate() throws Exception {

        MvcResult created = mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "UPDATE",
                                "60.00", "90.00", "S")))
                .andExpect(status().isOk())
                .andReturn();

        Integer productId = JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                NAME_PREFIX + "UPDATE",
                                "70.00", "100.50", "L 码")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product updated = productMapper.selectById(productId.longValue());

        assertEquals(0,
                new BigDecimal("70.00").compareTo(updated.getPrice()));
        assertEquals(0,
                new BigDecimal("100.50").compareTo(updated.getOriginalPrice()));
        assertEquals("L 码", updated.getSize());
    }

    // ==================== 9. 旧商品原价/尺寸为空时正常展示 ====================

    @Test
    void shouldDisplayLegacyProductWithoutOriginalPriceAndSize() throws Exception {

        Product legacy = new Product();
        legacy.setMerchantId(merchant.getId());
        legacy.setCategoryId(categoryId);
        legacy.setName(NAME_PREFIX + "LEGACY");
        legacy.setDescription("第七阶段旧数据兼容");
        legacy.setPrice(new BigDecimal("66.00"));
        legacy.setStock(5);
        legacy.setSales(0);
        legacy.setConditionLevel(VALID_CONDITION);
        legacy.setNegotiable(0);
        legacy.setStatus("ON_SALE");
        legacy.setCreatedAt(LocalDateTime.now());

        productMapper.insert(legacy);

        assertNull(productMapper.selectById(legacy.getId()).getOriginalPrice());
        assertNull(productMapper.selectById(legacy.getId()).getSize());

        // 列表：按关键词精确定位，原价/尺寸返回 null，不出现 null 字符串
        mockMvc.perform(get("/products")
                        .param("keyword", NAME_PREFIX + "LEGACY")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.records[0].product.price")
                        .value(66.00))
                .andExpect(jsonPath("$.data.records[0].product.originalPrice")
                        .value(nullValue()))
                .andExpect(jsonPath("$.data.records[0].product.size")
                        .value(nullValue()));

        // 详情：仍可正常查询
        mockMvc.perform(get("/products/" + legacy.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.product.price").value(66.00))
                .andExpect(jsonPath("$.data.product.originalPrice")
                        .value(nullValue()))
                .andExpect(jsonPath("$.data.product.size").value(nullValue()));
    }

    // ==================== 10. 下单金额仍取 price ====================

    @Test
    void shouldUsePriceInsteadOfOriginalPriceForOrderAmount() throws Exception {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(NAME_PREFIX + "ORDER");
        product.setDescription("第七阶段下单金额校验");
        product.setPrice(new BigDecimal("80.00"));
        product.setOriginalPrice(new BigDecimal("120.00"));
        product.setSize("M");
        product.setStock(5);
        product.setSales(0);
        product.setConditionLevel(VALID_CONDITION);
        product.setNegotiable(0);
        product.setStatus("ON_SALE");
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        MvcResult cartResult = mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId()
                                + ",\"quantity\":1}"))
                .andExpect(status().isOk())
                .andReturn();

        Long cartItemId = ((Number) JsonPath.read(
                cartResult.getResponse().getContentAsString(),
                "$.data.id")).longValue();

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":[" + cartItemId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalAmount").value(80.00));

        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getUserId, buyerUser.getId())
                        .orderByDesc(Order::getId)
                        .last("LIMIT 1"));

        assertNotNull(order);
        assertEquals(0,
                new BigDecimal("80.00").compareTo(order.getTotalAmount()));

        MerchantOrder merchantOrder = merchantOrderMapper.selectOne(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, order.getId())
                        .last("LIMIT 1"));

        assertNotNull(merchantOrder);
        assertEquals(0,
                new BigDecimal("80.00")
                        .compareTo(merchantOrder.getTotalAmount()));

        OrderItem item = orderItemMapper.selectOne(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getMerchantOrderId,
                                merchantOrder.getId())
                        .last("LIMIT 1"));

        assertNotNull(item);
        assertEquals(0,
                new BigDecimal("80.00").compareTo(item.getAmount()));
    }

    // ==================== 测试辅助 ====================

    private String productJson(
            String name,
            String price,
            String originalPrice,
            String size) {

        StringBuilder json = new StringBuilder("{")
                .append("\"categoryId\":").append(categoryId).append(",")
                .append("\"name\":\"").append(name).append("\",")
                .append("\"description\":\"第七阶段商品字段扩展\",")
                .append("\"price\":").append(price).append(",")
                .append("\"stock\":10,")
                .append("\"conditionLevel\":\"").append(VALID_CONDITION)
                .append("\",")
                .append("\"negotiable\":0,")
                .append("\"imageUrls\":[\"https://example.com/s7.png\"]");

        if (originalPrice != null) {
            json.append(",\"originalPrice\":").append(originalPrice);
        }

        if (size != null) {
            json.append(",\"size\":\"").append(size).append("\"");
        }

        return json.append("}").toString();
    }

    private long countProducts(String name) {

        return productMapper.selectCount(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getName, name));
    }

    private Product selectProduct(String name) {

        return productMapper.selectOne(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getName, name)
                        .last("LIMIT 1"));
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("第七阶段测试用户");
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
        merchant.setShopName("S7 商品字段测试店铺");
        merchant.setShopDescription("第七阶段商品字段扩展测试商家");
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

            cleanOrdersOfTestUsers();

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
        } else {
            cleanOrdersOfTestUsers();
        }

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_MERCHANT, USER_BUYER)));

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

    private void cleanOrdersOfTestUsers() {

        List<Long> userIds = new ArrayList<>();

        for (User user : userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_MERCHANT, USER_BUYER)))) {
            userIds.add(user.getId());
        }

        if (userIds.isEmpty()) {
            return;
        }

        List<Long> orderIds = new ArrayList<>();

        for (Order order : orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, userIds))) {
            orderIds.add(order.getId());
        }

        if (orderIds.isEmpty()) {
            return;
        }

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
}
