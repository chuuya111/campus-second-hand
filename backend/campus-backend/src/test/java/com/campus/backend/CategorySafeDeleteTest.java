package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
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

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S12 商品分类安全删除与停用分类使用限制测试。
 *
 * <p>覆盖：无关联停用分类可删除、有商品关联（含软删除商品）拒绝删除、
 * 停用分类不出现在公开分类列表、停用分类不可用于新增商品、
 * 编辑历史商品可保留原停用分类、不能切换到其他停用分类。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class CategorySafeDeleteTest {

    private static final String CATEGORY_PREFIX = "S612_CAT_";
    private static final String PRODUCT_PREFIX = "S612P_";

    private static final String USER_ADMIN = "s612_admin";
    private static final String USER_MERCHANT = "s612_cat_merchant";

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
    private CategoryMapper categoryMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private ProductImageMapper productImageMapper;

    @Autowired
    private ProductAuditMapper productAuditMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User admin;
    private User merchantUser;
    private Merchant merchant;

    private String adminToken;
    private String merchantToken;

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        admin = createUser(USER_ADMIN, "ADMIN");
        merchantUser = createUser(USER_MERCHANT, "USER");
        merchant = createMerchant(merchantUser.getId());

        adminToken = jwtUtil.generateToken(
                admin.getId(), admin.getUsername());
        merchantToken = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 删除规则 ====================

    @Test
    void shouldDeleteDisabledCategoryWithoutProducts() throws Exception {

        Long categoryId = createCategory("S612_CAT_EMPTY", 0);

        mockMvc.perform(delete("/admin/categories/" + categoryId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("分类删除成功"));

        assertNull(categoryMapper.selectById(categoryId), "分类应被删除");
    }

    @Test
    void shouldRejectDeletingCategoryReferencedByProducts() throws Exception {

        Long categoryId = createCategory("S612_CAT_USED", 1);
        createProduct("S612P_USED", categoryId, "ON_SALE", 0);

        mockMvc.perform(delete("/admin/categories/" + categoryId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("该分类仍有关联商品，不能删除"));

        assertNotNull(categoryMapper.selectById(categoryId), "分类不得被删除");
    }

    @Test
    void shouldRejectDeletingDisabledCategoryWithSoftDeletedProduct()
            throws Exception {

        Long categoryId = createCategory("S612_CAT_SOFT", 0);
        createProduct("S612P_SOFT", categoryId, "OFF_SALE", 1);

        mockMvc.perform(delete("/admin/categories/" + categoryId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("该分类仍有关联商品，不能删除"));

        assertNotNull(categoryMapper.selectById(categoryId),
                "存在软删除商品时也不得删除分类");
    }

    @Test
    void shouldRejectDeleteOperationForNonAdmin() throws Exception {

        Long categoryId = createCategory("S612_CAT_AUTH", 0);

        mockMvc.perform(delete("/admin/categories/" + categoryId)
                        .header("Authorization", "Bearer " + merchantToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("无权访问分类管理"));

        assertNotNull(categoryMapper.selectById(categoryId));
    }

    // ==================== 停用分类使用限制 ====================

    @Test
    void shouldHideDisabledCategoryFromPublicList() throws Exception {

        Long enabledId = createCategory("S612_CAT_ON", 1);
        Long disabledId = createCategory("S612_CAT_OFF", 0);

        mockMvc.perform(get("/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[*].id", hasItem(enabledId.intValue())))
                .andExpect(jsonPath("$.data[*].id",
                        not(hasItem(disabledId.intValue()))));
    }

    @Test
    void shouldRejectCreatingProductWithDisabledCategory() throws Exception {

        Long disabledId = createCategory("S612_CAT_NEW_OFF", 0);

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("S612P_NEW_DISABLED", disabledId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品分类不存在或已停用"));

        assertEquals(0L, productMapper.selectCount(
                new LambdaQueryWrapper<Product>()
                        .likeRight(Product::getName, "S612P_NEW_DISABLED")));
    }

    @Test
    void shouldAllowKeepingOriginalDisabledCategoryWhenEditingProduct()
            throws Exception {

        Long disabledId = createCategory("S612_CAT_KEEP", 0);
        Long productId = createProduct(
                "S612P_KEEP", disabledId, "OFF_SALE", 0);

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("S612P_KEEP_EDITED", disabledId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product updated = productMapper.selectById(productId);

        assertEquals(disabledId, updated.getCategoryId(),
                "历史商品应保留原停用分类");
        assertEquals("S612P_KEEP_EDITED", updated.getName());
        assertEquals("PENDING", updated.getStatus(),
                "修改后应重新进入待审核");
    }

    @Test
    void shouldRejectSwitchingProductToAnotherDisabledCategory()
            throws Exception {

        Long enabledId = createCategory("S612_CAT_SWITCH_ON", 1);
        Long disabledId = createCategory("S612_CAT_SWITCH_OFF", 0);
        Long productId = createProduct(
                "S612P_SWITCH", enabledId, "OFF_SALE", 0);

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson("S612P_SWITCH", disabledId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品分类不存在或已停用"));

        assertEquals(enabledId, productMapper.selectById(productId)
                .getCategoryId(), "失败时不得修改商品分类");
    }

    // ==================== 测试辅助 ====================

    private String productJson(String name, Long categoryId) {
        return "{"
                + "\"name\":\"" + name + "\","
                + "\"description\":\"S12 分类测试商品\","
                + "\"conditionLevel\":\"九成新\","
                + "\"price\":10.00,"
                + "\"stock\":5,"
                + "\"negotiable\":0,"
                + "\"categoryId\":" + categoryId + ","
                + "\"imageUrls\":[]"
                + "}";
    }

    private Long createCategory(String name, int status) {

        Category category = new Category();
        category.setName(name);
        category.setSortOrder(0);
        category.setStatus(status);
        category.setCreatedAt(LocalDateTime.now());

        categoryMapper.insert(category);

        return category.getId();
    }

    private Long createProduct(
            String name, Long categoryId, String productStatus, int deleted) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S12 分类测试商品");
        product.setPrice(new BigDecimal("10.00"));
        product.setStock(5);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus(productStatus);
        product.setDeleted(deleted);
        product.setCreatedAt(LocalDateTime.now());

        if (deleted == 1) {
            product.setDeletedAt(LocalDateTime.now());
        }

        productMapper.insert(product);

        return product.getId();
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S12 测试用户");
        user.setPhone("13700000000");
        user.setEmail(username + "@test.com");
        user.setRole(role);
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId) {

        Merchant testMerchant = new Merchant();
        testMerchant.setUserId(userId);
        testMerchant.setShopName("S612 分类测试店铺");
        testMerchant.setShopDescription("S12 分类安全删除测试商家");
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

        List<Product> products = productMapper.selectList(
                new LambdaQueryWrapper<Product>()
                        .likeRight(Product::getName, PRODUCT_PREFIX));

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

        categoryMapper.delete(
                new LambdaQueryWrapper<Category>()
                        .likeRight(Category::getName, CATEGORY_PREFIX));

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                List.of(USER_ADMIN, USER_MERCHANT)));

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
