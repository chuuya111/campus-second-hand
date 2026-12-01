package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.controller.ProductController;
import com.campus.backend.dto.ProductCreateRequest;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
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
import org.springframework.dao.DataIntegrityViolationException;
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

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品模块异常处理与权限测试
 * 使用独立测试账号、商家和商品，测试前后自动清理
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductExceptionHandlingTest {

    private static final String NAME_PREFIX = "S451_";

    private static final String USER_A = "s451_merchant_a";
    private static final String USER_B = "s451_merchant_b";
    private static final String USER_PENDING = "s451_merchant_pending";
    private static final String USER_ADMIN = "s451_admin";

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
    private CategoryMapper categoryMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User merchantUserA;
    private User merchantUserB;
    private User pendingMerchantUser;
    private User adminUser;

    private Merchant merchantA;
    private Merchant merchantB;

    private Long categoryId;

    private String tokenA;
    private String tokenB;
    private String tokenPendingMerchant;
    private String tokenAdmin;

    private Product productOnSaleA;
    private Product productOnSaleB;
    private Product productPendingA;
    private Product productApprovedA;
    private Product productNoStockA;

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

        merchantUserA = createUser(USER_A, "USER");
        merchantUserB = createUser(USER_B, "USER");
        pendingMerchantUser = createUser(USER_PENDING, "USER");
        adminUser = createUser(USER_ADMIN, "ADMIN");

        merchantA = createMerchant(merchantUserA.getId(), "APPROVED");
        merchantB = createMerchant(merchantUserB.getId(), "APPROVED");
        createMerchant(pendingMerchantUser.getId(), "PENDING");

        tokenA = jwtUtil.generateToken(
                merchantUserA.getId(), merchantUserA.getUsername());
        tokenB = jwtUtil.generateToken(
                merchantUserB.getId(), merchantUserB.getUsername());
        tokenPendingMerchant = jwtUtil.generateToken(
                pendingMerchantUser.getId(),
                pendingMerchantUser.getUsername());
        tokenAdmin = jwtUtil.generateToken(
                adminUser.getId(), adminUser.getUsername());

        productOnSaleA = createProduct(
                "S451_A_ON_SALE", merchantA.getId(), "ON_SALE", 10);
        productOnSaleB = createProduct(
                "S451_B_ON_SALE", merchantB.getId(), "ON_SALE", 10);
        productPendingA = createProduct(
                "S451_A_PENDING", merchantA.getId(), "PENDING", 10);
        productApprovedA = createProduct(
                "S451_A_APPROVED", merchantA.getId(), "APPROVED", 10);
        productNoStockA = createProduct(
                "S451_A_NO_STOCK", merchantA.getId(), "APPROVED", 0);
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 404 ====================

    @Test
    void shouldReturn404WhenProductDetailMissing() throws Exception {

        mockMvc.perform(get("/products/99999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品不存在"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn404WhenProductDetailNotOnSale() throws Exception {

        mockMvc.perform(get("/products/" + productPendingA.getId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品不存在或当前不可查看"));
    }

    @Test
    void shouldReturn404WhenUpdateMissingProduct() throws Exception {

        mockMvc.perform(put("/products/99999999")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validProductJson("S451_MISSING")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("商品不存在"));
    }

    @Test
    void shouldReturn404WhenAuditMissingProduct() throws Exception {

        mockMvc.perform(put("/admin/products/99999999/audit")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .param("status", "APPROVED"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("商品不存在"));
    }

    // ==================== 403 ====================

    @Test
    void shouldReturn403WhenUpdateOtherMerchantProduct() throws Exception {

        mockMvc.perform(put("/products/" + productOnSaleB.getId())
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validProductJson("S451_HACKED")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("不能修改其他商家的商品"));

        Product unchanged = productMapper.selectById(
                productOnSaleB.getId());
        assertEquals("S451_B_ON_SALE", unchanged.getName());
    }

    @Test
    void shouldReturn403WhenNormalUserAccessAdminAudit() throws Exception {

        mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权查看待审核商品"));

        mockMvc.perform(put("/admin/products/"
                        + productPendingA.getId() + "/audit")
                        .header("Authorization", "Bearer " + tokenA)
                        .param("status", "APPROVED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("无权审核商品"));
    }

    // ==================== 400 业务异常 ====================

    @Test
    void shouldReturn400WhenPendingMerchantPublish() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization",
                                "Bearer " + tokenPendingMerchant)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validProductJson("S451_PENDING_PUBLISH")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商家尚未审核通过，不能发布商品"));
    }

    @Test
    void shouldReturn400WhenInvalidStatusTransition() throws Exception {

        mockMvc.perform(put("/products/" + productPendingA.getId()
                        + "/on-sale")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("只有审核通过或已下架的商品才能上架"));

        mockMvc.perform(put("/products/" + productOnSaleA.getId()
                        + "/on-sale")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn400WhenStockNotEnough() throws Exception {

        mockMvc.perform(put("/products/" + productNoStockA.getId()
                        + "/on-sale")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品库存不足，不能上架"));
    }

    @Test
    void shouldReturn400WhenAuditNonPendingProduct() throws Exception {

        mockMvc.perform(put("/admin/products/"
                        + productOnSaleA.getId() + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .param("status", "APPROVED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("该商品不是待审核状态，不能重复审核"));
    }

    // ==================== 401 ====================

    @Test
    void shouldReturn401WhenTokenMissing() throws Exception {

        mockMvc.perform(get("/products/my"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()));

        mockMvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validProductJson("S451_NO_TOKEN")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturn401WhenTokenInvalid() throws Exception {

        mockMvc.perform(get("/products/my")
                        .header("Authorization",
                                "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldReturn401WhenBearerFormatWrong() throws Exception {

        mockMvc.perform(get("/products/my")
                        .header("Authorization", "Token " + tokenA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"));
    }

    @Test
    void shouldReturn401WhenTokenBlank() throws Exception {

        mockMvc.perform(get("/products/my")
                        .header("Authorization", "Bearer    "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message")
                        .value("请提供有效的登录凭证"));
    }

    // ==================== 删除接口 ====================

    @Test
    void shouldReturnUnifiedErrorWhenDeleteOnSaleProduct() throws Exception {

        mockMvc.perform(delete("/products/" + productOnSaleA.getId())
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("请先将商品下架，再删除商品"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldNotLeakInternalErrorWhenDeleteThrowsDatabaseException()
            throws Exception {

        ProductService mockService = mock(ProductService.class);

        doThrow(new DataIntegrityViolationException(
                "SQL [delete from product where id=?] "
                        + "java.sql.SQLException: "
                        + "Cannot delete, password=root"))
                .when(mockService)
                .deleteProduct(anyString(), anyLong());

        MockMvc standalone = MockMvcBuilders
                .standaloneSetup(new ProductController(mockService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        MvcResult result = standalone.perform(
                        delete("/products/1")
                                .header("Authorization",
                                        "Bearer any-token"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("系统繁忙，请稍后重试"))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertFalse(body.contains("SQL"), "响应不能包含 SQL 信息");
        assertFalse(body.contains("java.sql"), "响应不能包含驱动异常");
        assertFalse(body.contains("password"), "响应不能包含敏感信息");
        assertFalse(body.contains("root"), "响应不能包含账号信息");
    }

    // ==================== 正常流程不受影响 ====================

    @Test
    void shouldKeepNormalProductOperationsWorking() throws Exception {

        // 正常发布
        MvcResult created = mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validProductJson("S451_NORMAL_PUBLISH")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();

        Integer createdId = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.id");

        // 正常删除自己待审核的商品
        mockMvc.perform(delete("/products/" + createdId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("商品删除成功"));

        // 正常上架已审核商品
        mockMvc.perform(put("/products/" + productApprovedA.getId()
                        + "/on-sale")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("商品上架成功"));

        // 正常查看已上架商品详情
        mockMvc.perform(get("/products/" + productApprovedA.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.product.id")
                        .value(productApprovedA.getId().intValue()));
    }

    @Test
    void shouldAllowAdminQueryPendingProducts() throws Exception {

        mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    // ==================== 测试辅助 ====================

    private String validProductJson(String name) {

        return "{"
                + "\"categoryId\":" + categoryId + ","
                + "\"name\":\"" + name + "\","
                + "\"description\":\"S4-5-1 异常处理测试商品\","
                + "\"price\":99.00,"
                + "\"stock\":10,"
                + "\"conditionLevel\":\"S451_NEW\","
                + "\"negotiable\":1,"
                + "\"imageUrls\":[\"https://example.com/s451.png\"]"
                + "}";
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-1 测试用户");
        user.setPhone("13700000000");
        user.setEmail(username + "@test.com");
        user.setRole(role);
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId, String auditStatus) {

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setShopName("S451 测试店铺");
        merchant.setShopDescription("S4-5-1 异常处理测试商家");
        merchant.setIdCardImage("https://example.com/id.png");
        merchant.setBusinessLicenseImage("https://example.com/license.png");
        merchant.setLevel(1);
        merchant.setFeeRate(new BigDecimal("0.05"));
        merchant.setSatisfactionRate(new BigDecimal("100.00"));
        merchant.setCreatedAt(LocalDateTime.now());
        merchant.setAuditStatus(auditStatus);

        merchantMapper.insert(merchant);

        return merchant;
    }

    private Product createProduct(
            String name,
            Long merchantId,
            String status,
            int stock) {

        Product product = new Product();
        product.setMerchantId(merchantId);
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-1 异常处理测试商品");
        product.setPrice(new BigDecimal("99.00"));
        product.setStock(stock);
        product.setSales(0);
        product.setConditionLevel("S451_NEW");
        product.setNegotiable(1);
        product.setStatus(status);
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product;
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

            productImageMapper.delete(
                    new LambdaQueryWrapper<ProductImage>()
                            .in(ProductImage::getProductId, productIds));

            productAuditMapper.delete(
                    new LambdaQueryWrapper<ProductAudit>()
                            .in(ProductAudit::getProductId, productIds));

            cartItemMapper.delete(
                    new LambdaQueryWrapper<CartItem>()
                            .in(CartItem::getProductId, productIds));

            productMapper.deleteBatchIds(productIds);
        }

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_A, USER_B,
                                        USER_PENDING, USER_ADMIN)));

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
