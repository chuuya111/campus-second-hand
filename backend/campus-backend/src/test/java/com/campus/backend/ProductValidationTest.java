package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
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

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品参数校验测试（S4-5-2）
 * 覆盖成色、描述、价格、库存、审核备注及图片/分类校验
 * 使用独立测试账号与商品，测试前后自动清理
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductValidationTest {

    private static final String NAME_PREFIX = "S452_";

    private static final String USER_MERCHANT = "s452_merchant";
    private static final String USER_ADMIN = "s452_admin";

    /** 数据库中现存商品使用的合法成色值 */
    private static final String VALID_CONDITION = "九成新";

    private static final int MAX_DESCRIPTION_BYTES = 65535;
    private static final int MAX_AUDIT_REMARK_LENGTH = 500;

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

    private User merchantUser;
    private User adminUser;

    private Merchant merchant;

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
        adminUser = createUser(USER_ADMIN, "ADMIN");

        merchant = createMerchant(merchantUser.getId());

        merchantToken = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
        adminToken = jwtUtil.generateToken(
                adminUser.getId(), adminUser.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== conditionLevel ====================

    @Test
    void shouldAcceptValidConditionOnCreateAndUpdate() throws Exception {

        MvcResult created = mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_CONDITION_OK",
                                "S4-5-2 成色校验",
                                "99.00", "10",
                                VALID_CONDITION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.conditionLevel")
                        .value(VALID_CONDITION))
                .andReturn();

        Integer productId = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_CONDITION_OK_UPDATED",
                                "S4-5-2 成色校验修改",
                                "88.00", "8",
                                VALID_CONDITION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product updated = productMapper.selectById(productId.longValue());

        assertEquals(VALID_CONDITION, updated.getConditionLevel());
        assertEquals("PENDING", updated.getStatus());
    }

    @Test
    void shouldRejectTooLongCondition() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_CONDITION_LONG",
                                "S4-5-2 成色超长",
                                "99.00", "10",
                                "新".repeat(31))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品成色不能超过30个字符"))
                .andExpect(jsonPath("$.data").value(nullValue()));

        assertEquals(0L, countProducts("S452_CONDITION_LONG"));
    }

    @Test
    void shouldRejectEmptyCondition() throws Exception {

        // 缺少 conditionLevel 字段
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJsonWithoutCondition(
                                "S452_CONDITION_NULL")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品成色不能为空"))
                .andExpect(jsonPath("$.data").value(nullValue()));

        // 纯空白成色
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_CONDITION_BLANK",
                                "S4-5-2 成色空白",
                                "99.00", "10", "   ")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品成色不能为空"));

        assertEquals(0L, countProducts("S452_CONDITION_NULL"));
        assertEquals(0L, countProducts("S452_CONDITION_BLANK"));
    }

    @Test
    void shouldTrimConditionBeforeSave() throws Exception {

        // 首尾空白去除后正好 30 个字符，同时覆盖长度上限边界
        String paddedCondition = "  " + "新".repeat(30) + "  ";

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_CONDITION_TRIM",
                                "S4-5-2 成色去空白",
                                "99.00", "10", paddedCondition)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.conditionLevel")
                        .value("新".repeat(30)));

        Product product = selectProduct("S452_CONDITION_TRIM");

        assertNotNull(product);
        assertEquals("新".repeat(30), product.getConditionLevel());
        assertEquals(30, product.getConditionLevel().length());
    }

    // ==================== description ====================

    @Test
    void shouldAcceptMaxLengthDescription() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_DESC_MAX",
                                "a".repeat(MAX_DESCRIPTION_BYTES),
                                "99.00", "10",
                                VALID_CONDITION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product product = selectProduct("S452_DESC_MAX");

        assertNotNull(product);
        assertEquals(MAX_DESCRIPTION_BYTES,
                product.getDescription().getBytes(
                        java.nio.charset.StandardCharsets.UTF_8).length);
    }

    @Test
    void shouldRejectTooLongDescription() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_DESC_LONG",
                                "a".repeat(MAX_DESCRIPTION_BYTES + 1),
                                "99.00", "10",
                                VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品描述过长，最多支持65535字节"));

        assertEquals(0L, countProducts("S452_DESC_LONG"));
    }

    // ==================== price ====================

    @Test
    void shouldRejectZeroOrNegativePrice() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_PRICE_ZERO", "S4-5-2 价格校验",
                                "0", "10", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品价格必须大于0"));

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_PRICE_NEGATIVE", "S4-5-2 价格校验",
                                "-1", "10", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品价格必须大于0"));

        assertEquals(0L, countProducts("S452_PRICE_ZERO"));
        assertEquals(0L, countProducts("S452_PRICE_NEGATIVE"));
    }

    @Test
    void shouldRejectPriceWithTooManyDecimals() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_PRICE_SCALE", "S4-5-2 价格精度",
                                "12.345", "10", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品价格最多保留2位小数"));

        assertEquals(0L, countProducts("S452_PRICE_SCALE"));
    }

    @Test
    void shouldRejectPriceOverRange() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_PRICE_RANGE", "S4-5-2 价格范围",
                                "100000000.00", "10", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品价格不能超过99999999.99"));

        assertEquals(0L, countProducts("S452_PRICE_RANGE"));
    }

    // ==================== stock ====================

    @Test
    void shouldRejectNegativeStock() throws Exception {

        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_STOCK_NEGATIVE", "S4-5-2 库存校验",
                                "99.00", "-1", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("商品库存不能小于0"));

        assertEquals(0L, countProducts("S452_STOCK_NEGATIVE"));
    }

    @Test
    void shouldRejectStockOverDatabaseRange() throws Exception {

        // int 上限 2147483647，超出后 JSON 反序列化失败，统一返回 400
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_STOCK_OVERFLOW", "S4-5-2 库存越界",
                                "99.00", "2147483648", VALID_CONDITION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        assertEquals(0L, countProducts("S452_STOCK_OVERFLOW"));
    }

    // ==================== audit remark ====================

    @Test
    void shouldAcceptMaxLengthAuditRemark() throws Exception {

        Long productId = createPendingProduct("S452_AUDIT_MAX");

        String remark = "备".repeat(MAX_AUDIT_REMARK_LENGTH);

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "REJECTED")
                        .param("remark", remark))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals("REJECTED",
                productMapper.selectById(productId).getStatus());

        ProductAudit audit = selectLatestAudit(productId);

        assertNotNull(audit);
        assertEquals(MAX_AUDIT_REMARK_LENGTH,
                audit.getAuditRemark().length());
    }

    @Test
    void shouldRejectTooLongAuditRemark() throws Exception {

        Long productId = createPendingProduct("S452_AUDIT_LONG");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + adminToken)
                        .param("status", "REJECTED")
                        .param("remark",
                                "备".repeat(MAX_AUDIT_REMARK_LENGTH + 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("审核备注不能超过500个字符"));

        // 校验失败后商品仍保持待审核，审核记录未被写入
        assertEquals("PENDING",
                productMapper.selectById(productId).getStatus());
        assertEquals(1L, countAudits(productId));
    }

    // ==================== 正常流程与既有校验 ====================

    @Test
    void shouldKeepNormalCreateAndUpdateWorking() throws Exception {

        MvcResult created = mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_NORMAL", "S4-5-2 正常发布",
                                "199.99", "20", VALID_CONDITION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();

        Integer productId = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(put("/products/" + productId)
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                "S452_NORMAL_UPDATED", "S4-5-2 正常修改",
                                "188.88", "18", VALID_CONDITION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Product updated = productMapper.selectById(productId.longValue());

        assertEquals("S452_NORMAL_UPDATED", updated.getName());
        assertEquals(0, new BigDecimal("188.88")
                .compareTo(updated.getPrice()));
        assertEquals(Integer.valueOf(18), updated.getStock());
        assertEquals("PENDING", updated.getStatus());
    }

    @Test
    void shouldKeepImageAndCategoryValidationWorking() throws Exception {

        // 图片超过 10 张
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJsonWithImages(
                                "S452_IMAGE_TOO_MANY",
                                buildImageArray(11))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品图片最多上传10张"));

        // 图片地址为空
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJsonWithImages(
                                "S452_IMAGE_BLANK", "[\"  \"]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品图片地址不能为空且不能超过500个字符"));

        // 分类不存在
        mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJsonWithCategory(
                                "S452_CATEGORY_MISSING", 99999999L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品分类不存在或已停用"));

        assertEquals(0L, countProducts("S452_IMAGE_TOO_MANY"));
        assertEquals(0L, countProducts("S452_IMAGE_BLANK"));
        assertEquals(0L, countProducts("S452_CATEGORY_MISSING"));
    }

    // ==================== 测试辅助 ====================

    private String productJson(
            String name,
            String description,
            String price,
            String stock,
            String conditionLevel) {

        return "{"
                + "\"categoryId\":" + categoryId + ","
                + "\"name\":\"" + name + "\","
                + "\"description\":\"" + description + "\","
                + "\"price\":" + price + ","
                + "\"stock\":" + stock + ","
                + "\"conditionLevel\":\"" + conditionLevel + "\","
                + "\"negotiable\":1,"
                + "\"imageUrls\":[\"https://example.com/s452.png\"]"
                + "}";
    }

    private String productJsonWithImages(
            String name, String imageArray) {

        return "{"
                + "\"categoryId\":" + categoryId + ","
                + "\"name\":\"" + name + "\","
                + "\"description\":\"S4-5-2 图片校验\","
                + "\"price\":99.00,"
                + "\"stock\":10,"
                + "\"conditionLevel\":\"" + VALID_CONDITION + "\","
                + "\"negotiable\":1,"
                + "\"imageUrls\":" + imageArray
                + "}";
    }

    private String productJsonWithoutCondition(String name) {

        return "{"
                + "\"categoryId\":" + categoryId + ","
                + "\"name\":\"" + name + "\","
                + "\"description\":\"S4-5-2 成色为空\","
                + "\"price\":99.00,"
                + "\"stock\":10,"
                + "\"negotiable\":1,"
                + "\"imageUrls\":[\"https://example.com/s452.png\"]"
                + "}";
    }

    private String productJsonWithCategory(String name, Long categoryIdValue) {

        return "{"
                + "\"categoryId\":" + categoryIdValue + ","
                + "\"name\":\"" + name + "\","
                + "\"description\":\"S4-5-2 分类校验\","
                + "\"price\":99.00,"
                + "\"stock\":10,"
                + "\"conditionLevel\":\"" + VALID_CONDITION + "\","
                + "\"negotiable\":1,"
                + "\"imageUrls\":[\"https://example.com/s452.png\"]"
                + "}";
    }

    private String buildImageArray(int count) {

        StringBuilder builder = new StringBuilder("[");

        for (int i = 0; i < count; i++) {
            if (i > 0) {
                builder.append(",");
            }
            builder.append("\"https://example.com/")
                    .append(i)
                    .append(".png\"");
        }

        return builder.append("]").toString();
    }

    private Long createPendingProduct(String name) throws Exception {

        MvcResult created = mockMvc.perform(post("/products")
                        .header("Authorization", "Bearer " + merchantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson(
                                name, "S4-5-2 审核备注校验",
                                "99.00", "10", VALID_CONDITION)))
                .andExpect(status().isOk())
                .andReturn();

        Integer productId = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.id");

        return productId.longValue();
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

    private ProductAudit selectLatestAudit(Long productId) {

        return productAuditMapper.selectOne(
                new LambdaQueryWrapper<ProductAudit>()
                        .eq(ProductAudit::getProductId, productId)
                        .orderByDesc(ProductAudit::getId)
                        .last("LIMIT 1"));
    }

    private long countAudits(Long productId) {

        return productAuditMapper.selectCount(
                new LambdaQueryWrapper<ProductAudit>()
                        .eq(ProductAudit::getProductId, productId));
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-2 测试用户");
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
        merchant.setShopName("S452 测试店铺");
        merchant.setShopDescription("S4-5-2 参数校验测试商家");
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
                                List.of(USER_MERCHANT, USER_ADMIN)));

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
