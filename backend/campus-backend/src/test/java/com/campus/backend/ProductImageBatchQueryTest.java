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
import com.jayway.jsonpath.JsonPath;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品列表图片批量查询测试（S4-5-4）
 * 通过 MyBatis 拦截器统计 SQL 次数，验证图片查询为一次批量查询而非 N+1
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(ProductImageBatchQueryTest.SqlQueryConfig.class)
class ProductImageBatchQueryTest {

    private static final String NAME_PREFIX = "S454_";

    private static final String USER_MERCHANT = "s454_merchant";

    private static final LocalDateTime BASE_TIME =
            LocalDateTime.of(2026, 1, 1, 12, 0, 0);

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SqlQueryCounter queryCounter;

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

    private MockMvc mockMvc;

    private Merchant merchant;

    private Long categoryId;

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

        User merchantUser = createUser(USER_MERCHANT);
        merchant = createMerchant(merchantUser.getId());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 图片归属与排序 ====================

    @Test
    void shouldReturnImagesInListWithSingleBatchQuery() throws Exception {

        Long first = createOnSaleProduct("S454_SINGLE", "100.00", 0);
        addImage(first, "https://example.com/s454/single-0.png", 0);
        addImage(first, "https://example.com/s454/single-1.png", 1);

        queryCounter.reset();

        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", "S454_SINGLE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andReturn();

        List<String> imageUrls = readFirstImageUrls(result);

        assertEquals(
                List.of("https://example.com/s454/single-0.png",
                        "https://example.com/s454/single-1.png"),
                imageUrls);

        // COUNT + 商品列表 + 图片批量查询，共 3 次 SQL
        assertEquals(3, queryCounter.get(),
                "图片应通过一次批量查询完成，不能是 N+1");
    }

    @Test
    void shouldNotMixImagesBetweenProducts() throws Exception {

        Long first = createOnSaleProduct("S454_MIX_A", "100.00", 1);
        Long second = createOnSaleProduct("S454_MIX_B", "100.00", 2);

        addImage(first, "https://example.com/s454/a-0.png", 0);
        addImage(second, "https://example.com/s454/b-0.png", 0);
        addImage(second, "https://example.com/s454/b-1.png", 1);

        queryCounter.reset();

        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", "S454_MIX_")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andReturn();

        Map<Long, List<String>> imagesByProductId = readImageUrlsByProductId(result);

        assertEquals(List.of("https://example.com/s454/a-0.png"),
                imagesByProductId.get(first));
        assertEquals(
                List.of("https://example.com/s454/b-0.png",
                        "https://example.com/s454/b-1.png"),
                imagesByProductId.get(second));

        assertEquals(3, queryCounter.get());
    }

    @Test
    void shouldSortImagesBySortOrder() throws Exception {

        Long productId = createOnSaleProduct("S454_SORT", "100.00", 0);

        addImage(productId, "https://example.com/s454/sort-2.png", 2);
        addImage(productId, "https://example.com/s454/sort-0.png", 0);
        addImage(productId, "https://example.com/s454/sort-1.png", 1);

        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", "S454_SORT"))
                .andExpect(status().isOk())
                .andReturn();

        assertEquals(
                List.of("https://example.com/s454/sort-0.png",
                        "https://example.com/s454/sort-1.png",
                        "https://example.com/s454/sort-2.png"),
                readFirstImageUrls(result));
    }

    @Test
    void shouldReturnEmptyArrayWhenProductHasNoImage() throws Exception {

        createOnSaleProduct("S454_NO_IMAGE", "100.00", 0);

        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", "S454_NO_IMAGE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].imageUrls").isArray())
                .andExpect(jsonPath("$.data.records[0].imageUrls").isEmpty())
                .andReturn();

        List<Map<String, Object>> records =
                JsonPath.read(body(result), "$.data.records");

        Object imageUrls = records.get(0).get("imageUrls");

        assertNotNull(imageUrls, "无图片时也应返回空数组而不是 null");
        assertTrue(((List<?>) imageUrls).isEmpty());
    }

    // ==================== 空结果与分页 ====================

    @Test
    void shouldNotQueryImagesWhenPageIsEmpty() throws Exception {

        // 没有任何匹配数据：只允许一次 COUNT 查询
        queryCounter.reset();

        mockMvc.perform(get("/products")
                        .param("keyword", "S454_NO_SUCH_PRODUCT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records").isEmpty())
                .andExpect(jsonPath("$.data.total").value(0));

        assertEquals(1, queryCounter.get(),
                "空分页结果不应执行商品列表和图片查询");

        // 页码超出总页数：同样不应执行图片查询
        createOnSaleProduct("S454_OVERFLOW", "100.00", 0);

        queryCounter.reset();

        mockMvc.perform(get("/products")
                        .param("keyword", "S454_OVERFLOW")
                        .param("page", "99")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records").isEmpty());

        assertEquals(1, queryCounter.get(),
                "超出总页数时不应执行商品列表和图片查询");
    }

    @Test
    void shouldReturnCorrectImagesOnBothPages() throws Exception {

        Long p1 = createOnSaleProduct("S454_PAGE_1", "100.00", 1);
        Long p2 = createOnSaleProduct("S454_PAGE_2", "100.00", 2);
        Long p3 = createOnSaleProduct("S454_PAGE_3", "100.00", 3);
        Long p4 = createOnSaleProduct("S454_PAGE_4", "100.00", 4);

        addImage(p1, "https://example.com/s454/page-1.png", 0);
        addImage(p2, "https://example.com/s454/page-2.png", 0);
        addImage(p3, "https://example.com/s454/page-3.png", 0);
        addImage(p4, "https://example.com/s454/page-4.png", 0);

        queryCounter.reset();

        MvcResult firstPage = mockMvc.perform(get("/products")
                        .param("keyword", "S454_PAGE_")
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andReturn();

        assertEquals(3, queryCounter.get(),
                "第一页图片应只查询一次批量 SQL");

        // 默认按 created_at 倒序，第一页为最新的两件
        Map<Long, List<String>> page1Images =
                readImageUrlsByProductId(firstPage);

        assertEquals(List.of("https://example.com/s454/page-4.png"),
                page1Images.get(p4));
        assertEquals(List.of("https://example.com/s454/page-3.png"),
                page1Images.get(p3));

        queryCounter.reset();

        MvcResult secondPage = mockMvc.perform(get("/products")
                        .param("keyword", "S454_PAGE_")
                        .param("page", "2")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andReturn();

        assertEquals(3, queryCounter.get(),
                "第二页图片同样只查询一次批量 SQL");

        Map<Long, List<String>> page2Images =
                readImageUrlsByProductId(secondPage);

        assertEquals(List.of("https://example.com/s454/page-2.png"),
                page2Images.get(p2));
        assertEquals(List.of("https://example.com/s454/page-1.png"),
                page2Images.get(p1));
    }

    // ==================== 兼容性 ====================

    @Test
    void shouldKeepFilterSortAndPageStructure() throws Exception {

        Long cheap = createOnSaleProduct("S454_FILTER_CHEAP", "10.00", 1);
        Long expensive = createOnSaleProduct("S454_FILTER_EXPENSIVE",
                "200.00", 2);

        addImage(cheap, "https://example.com/s454/cheap.png", 0);
        addImage(expensive, "https://example.com/s454/expensive.png", 0);

        MvcResult result = mockMvc.perform(get("/products")
                        .param("keyword", "S454_FILTER_")
                        .param("conditionLevel", "九成新")
                        .param("sort", "price_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andReturn();

        List<Map<String, Object>> records =
                JsonPath.read(body(result), "$.data.records");

        assertEquals(cheap, productIdOf(records.get(0)));
        assertEquals(expensive, productIdOf(records.get(1)));

        // 响应结构保持 S4-4 的字段集合
        Map<String, Object> data = JsonPath.read(body(result), "$.data");

        assertTrue(data.containsKey("page"));
        assertTrue(data.containsKey("size"));
        assertTrue(data.containsKey("total"));
        assertTrue(data.containsKey("totalPages"));
        assertTrue(data.containsKey("records"));
    }

    @Test
    void shouldKeepProductDetailUnchanged() throws Exception {

        Long productId = createOnSaleProduct("S454_DETAIL", "100.00", 0);
        addImage(productId, "https://example.com/s454/detail-0.png", 0);
        addImage(productId, "https://example.com/s454/detail-1.png", 1);

        queryCounter.reset();

        MvcResult result = mockMvc.perform(get("/products/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.product.id")
                        .value(productId.intValue()))
                .andExpect(jsonPath("$.data.imageUrls.length()").value(2))
                .andReturn();

        List<String> imageUrls = JsonPath.read(
                body(result), "$.data.imageUrls");

        assertEquals(
                List.of("https://example.com/s454/detail-0.png",
                        "https://example.com/s454/detail-1.png"),
                imageUrls);

        // 详情接口：商品查询 + 商家审核状态查询 + 图片查询，保持固定次数，防止退化为 N+1
        assertEquals(3, queryCounter.get(),
                "详情接口应为一次商品查询 + 一次商家查询 + 一次图片查询");
    }

    // ==================== SQL 计数 ====================

    public static class SqlQueryCounter {

        private final AtomicInteger count = new AtomicInteger();

        public void increment() {
            count.incrementAndGet();
        }

        public int get() {
            return count.get();
        }

        public void reset() {
            count.set(0);
        }
    }

    @Intercepts(@Signature(
            type = Executor.class,
            method = "query",
            args = {MappedStatement.class, Object.class,
                    RowBounds.class, ResultHandler.class}))
    public static class SqlQueryCountingInterceptor
            implements Interceptor {

        private final SqlQueryCounter counter;

        public SqlQueryCountingInterceptor(SqlQueryCounter counter) {
            this.counter = counter;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            counter.increment();
            return invocation.proceed();
        }
    }

    @TestConfiguration
    static class SqlQueryConfig {

        @Bean
        SqlQueryCounter sqlQueryCounter() {
            return new SqlQueryCounter();
        }

        @Bean
        Interceptor sqlQueryCountingInterceptor(SqlQueryCounter counter) {
            return new SqlQueryCountingInterceptor(counter);
        }
    }

    // ==================== 测试辅助 ====================

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    @SuppressWarnings("unchecked")
    private List<String> readFirstImageUrls(MvcResult result) throws Exception {

        List<Map<String, Object>> records =
                JsonPath.read(body(result), "$.data.records");

        return (List<String>) records.get(0).get("imageUrls");
    }

    @SuppressWarnings("unchecked")
    private Map<Long, List<String>> readImageUrlsByProductId(
            MvcResult result) throws Exception {

        List<Map<String, Object>> records =
                JsonPath.read(body(result), "$.data.records");

        Map<Long, List<String>> imagesByProductId = new java.util.HashMap<>();

        for (Map<String, Object> record : records) {
            Map<String, Object> product =
                    (Map<String, Object>) record.get("product");

            Long productId = ((Number) product.get("id")).longValue();

            imagesByProductId.put(productId,
                    (List<String>) record.get("imageUrls"));
        }

        return imagesByProductId;
    }

    private Long productIdOf(Map<String, Object> record) {

        @SuppressWarnings("unchecked")
        Map<String, Object> product =
                (Map<String, Object>) record.get("product");

        return ((Number) product.get("id")).longValue();
    }

    private Long createOnSaleProduct(
            String name, String price, int secondsOffset) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-4 图片批量查询测试商品");
        product.setPrice(new BigDecimal(price));
        product.setStock(10);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(1);
        product.setStatus("ON_SALE");
        product.setCreatedAt(BASE_TIME.plusSeconds(secondsOffset));

        productMapper.insert(product);

        return product.getId();
    }

    private void addImage(Long productId, String url, int sortOrder) {

        ProductImage image = new ProductImage();
        image.setProductId(productId);
        image.setImageUrl(url);
        image.setSortOrder(sortOrder);

        productImageMapper.insert(image);
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-4 测试用户");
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
        merchant.setShopName("S454 测试店铺");
        merchant.setShopDescription("S4-5-4 图片批量查询测试商家");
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
                        .eq(User::getUsername, USER_MERCHANT));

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
