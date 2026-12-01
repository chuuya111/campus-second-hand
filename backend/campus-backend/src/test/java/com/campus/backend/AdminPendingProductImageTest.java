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
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员待审核商品图片查询测试（S5-7-BE）
 * 验证 GET /admin/products/pending 返回商品图片、批量查询、权限与既有审核流程
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(ProductImageBatchQueryTest.SqlQueryConfig.class)
class AdminPendingProductImageTest {

    private static final String NAME_PREFIX = "S57BE_";

    private static final String USER_MERCHANT = "s57be_merchant";
    private static final String USER_ADMIN = "s57be_admin";
    private static final String USER_NORMAL = "s57be_user";

    private static final LocalDateTime BASE_TIME =
            LocalDateTime.of(2026, 2, 1, 10, 0, 0);

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProductImageBatchQueryTest.SqlQueryCounter queryCounter;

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
    private CategoryMapper categoryMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private Merchant merchant;

    private Long categoryId;

    private String adminToken;

    private String normalUserToken;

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

        User merchantUser = createUser(USER_MERCHANT, "USER");
        User admin = createUser(USER_ADMIN, "ADMIN");
        User normalUser = createUser(USER_NORMAL, "USER");

        merchant = createMerchant(merchantUser.getId());

        adminToken = jwtUtil.generateToken(admin.getId(), admin.getUsername());
        normalUserToken = jwtUtil.generateToken(
                normalUser.getId(), normalUser.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 图片返回 ====================

    @Test
    void shouldReturnPendingProductsWithImages() throws Exception {

        Long first = createProduct("S57BE_MULTI", "PENDING", 1);
        Long second = createProduct("S57BE_SINGLE", "PENDING", 2);

        addImage(first, "https://example.com/s57be/first-1.png", 1);
        addImage(first, "https://example.com/s57be/first-0.png", 0);
        addImage(second, "https://example.com/s57be/second-0.png", 0);

        MvcResult result = mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        Map<Long, Map<String, Object>> products = readProducts(result);

        assertEquals(
                List.of("https://example.com/s57be/first-0.png",
                        "https://example.com/s57be/first-1.png"),
                imageUrlsOf(products, first),
                "多张图片应按 sort_order 升序全部返回");

        assertEquals(
                List.of("https://example.com/s57be/second-0.png"),
                imageUrlsOf(products, second));

        assertEquals("PENDING", products.get(first).get("status"));
    }

    @Test
    void shouldReturnEmptyArrayWhenProductHasNoImage() throws Exception {

        Long productId = createProduct("S57BE_NO_IMAGE", "PENDING", 1);

        MvcResult result = mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();

        assertEquals(List.of(), imageUrlsOf(readProducts(result), productId),
                "无图片时应返回空数组而不是 null");
    }

    @Test
    void shouldNotMixImagesBetweenProducts() throws Exception {

        Long first = createProduct("S57BE_MIX_A", "PENDING", 1);
        Long second = createProduct("S57BE_MIX_B", "PENDING", 2);

        addImage(first, "https://example.com/s57be/a-0.png", 0);
        addImage(second, "https://example.com/s57be/b-0.png", 0);
        addImage(second, "https://example.com/s57be/b-1.png", 1);

        MvcResult result = mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();

        Map<Long, Map<String, Object>> products = readProducts(result);

        assertEquals(List.of("https://example.com/s57be/a-0.png"),
                imageUrlsOf(products, first));
        assertEquals(
                List.of("https://example.com/s57be/b-0.png",
                        "https://example.com/s57be/b-1.png"),
                imageUrlsOf(products, second));
    }

    // ==================== 批量查询 ====================

    @Test
    void shouldQueryImagesInSingleBatch() throws Exception {

        Long first = createProduct("S57BE_BATCH_A", "PENDING", 1);
        Long second = createProduct("S57BE_BATCH_B", "PENDING", 2);

        addImage(first, "https://example.com/s57be/batch-a.png", 0);
        addImage(second, "https://example.com/s57be/batch-b.png", 0);

        queryCounter.reset();

        mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 管理员查询 + 待审核商品查询 + 图片批量查询
        assertEquals(3, queryCounter.get(),
                "待审核商品图片必须一次批量查询，不能逐条查询");
    }

    // ==================== 权限 ====================

    @Test
    void shouldRejectNormalUser() throws Exception {

        createProduct("S57BE_FORBIDDEN", "PENDING", 1);

        mockMvc.perform(get("/admin/products/pending")
                        .header("Authorization", "Bearer " + normalUserToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldRejectMissingToken() throws Exception {

        mockMvc.perform(get("/admin/products/pending"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    // ==================== 既有筛选、排序与审核流程 ====================

    @Test
    void shouldKeepPendingFilterSortAndAuditWorkflow() throws Exception {

        Long earlier = createProduct("S57BE_EARLIER", "PENDING", 1);
        Long later = createProduct("S57BE_LATER", "PENDING", 2);
        Long onSale = createProduct("S57BE_ON_SALE", "ON_SALE", 3);

        addImage(earlier, "https://example.com/s57be/earlier.png", 0);

        MvcResult pendingBefore = mockMvc.perform(
                        get("/admin/products/pending")
                                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();

        Map<Long, Map<String, Object>> products =
                readProducts(pendingBefore);

        assertTrue(products.containsKey(earlier), "待审核商品应出现在列表");
        assertTrue(products.containsKey(later), "待审核商品应出现在列表");
        assertTrue(!products.containsKey(onSale), "非待审核商品不应出现");

        assertEquals(earlier, firstTestProductId(pendingBefore),
                "待审核列表应按创建时间升序返回");

        mockMvc.perform(put("/admin/products/" + earlier + "/audit")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "APPROVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("商品审核通过"));

        MvcResult pendingAfter = mockMvc.perform(
                        get("/admin/products/pending")
                                .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();

        Map<Long, Map<String, Object>> afterProducts =
                readProducts(pendingAfter);

        assertTrue(!afterProducts.containsKey(earlier),
                "审核通过后不应再出现在待审核列表");
        assertTrue(afterProducts.containsKey(later));
    }

    // ==================== 测试辅助 ====================

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    @SuppressWarnings("unchecked")
    private Map<Long, Map<String, Object>> readProducts(MvcResult result)
            throws Exception {

        List<Map<String, Object>> data = JsonPath.read(body(result), "$.data");

        Map<Long, Map<String, Object>> products = new java.util.HashMap<>();

        for (Map<String, Object> item : data) {
            products.put(((Number) item.get("id")).longValue(), item);
        }

        return products;
    }

    @SuppressWarnings("unchecked")
    private List<String> imageUrlsOf(
            Map<Long, Map<String, Object>> products, Long productId) {

        Map<String, Object> product = products.get(productId);

        assertNotNull(product, "待审核列表应包含商品 " + productId);

        Object imageUrls = product.get("imageUrls");

        assertNotNull(imageUrls, "imageUrls 字段必须存在");
        assertTrue(imageUrls instanceof List, "imageUrls 必须是数组");

        return (List<String>) imageUrls;
    }

    @SuppressWarnings("unchecked")
    private Long firstTestProductId(MvcResult result) throws Exception {

        List<Map<String, Object>> data = JsonPath.read(body(result), "$.data");

        for (Map<String, Object> item : data) {
            String name = (String) item.get("name");

            if (name != null && name.startsWith(NAME_PREFIX)) {
                return ((Number) item.get("id")).longValue();
            }
        }

        return null;
    }

    private Long createProduct(String name, String status, int minutesOffset) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S5-7-BE 待审核商品图片测试");
        product.setPrice(new BigDecimal("88.00"));
        product.setStock(5);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(1);
        product.setStatus(status);
        product.setCreatedAt(BASE_TIME.plusMinutes(minutesOffset));

        productMapper.insert(product);

        ProductAudit audit = new ProductAudit();
        audit.setProductId(product.getId());
        audit.setAuditStatus("PENDING");
        audit.setAuditRemark("测试数据");
        audit.setCreatedAt(LocalDateTime.now());

        productAuditMapper.insert(audit);

        return product.getId();
    }

    private void addImage(Long productId, String url, int sortOrder) {

        ProductImage image = new ProductImage();
        image.setProductId(productId);
        image.setImageUrl(url);
        image.setSortOrder(sortOrder);

        productImageMapper.insert(image);
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S5-7-BE 测试用户");
        user.setPhone("13600000000");
        user.setEmail(username + "@test.com");
        user.setRole(role);
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId) {

        Merchant created = new Merchant();
        created.setUserId(userId);
        created.setShopName("S57BE 测试店铺");
        created.setShopDescription("S5-7-BE 图片查询测试商家");
        created.setIdCardImage("https://example.com/id.png");
        created.setBusinessLicenseImage("https://example.com/license.png");
        created.setLevel(1);
        created.setFeeRate(new BigDecimal("0.05"));
        created.setSatisfactionRate(new BigDecimal("100.00"));
        created.setCreatedAt(LocalDateTime.now());
        created.setAuditStatus("APPROVED");

        merchantMapper.insert(created);

        return created;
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

            productMapper.deleteBatchIds(productIds);
        }

        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .in(User::getUsername,
                                USER_MERCHANT, USER_ADMIN, USER_NORMAL));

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
