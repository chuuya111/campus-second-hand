package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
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
import org.springframework.test.web.servlet.MockMvc;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商品审核并发安全测试（S4-5-3）
 * 使用真实数据库事务与真实并发线程，不使用 Mockito 模拟审核请求
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductAuditConcurrencyTest {

    private static final String NAME_PREFIX = "S453_";

    private static final String USER_MERCHANT = "s453_merchant";
    private static final String USER_ADMIN_1 = "s453_admin_1";
    private static final String USER_ADMIN_2 = "s453_admin_2";

    private static final String VALID_CONDITION = "九成新";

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

    @Autowired
    private ProductService productService;

    private MockMvc mockMvc;

    private Merchant merchant;

    private Long categoryId;

    private String tokenAdmin1;
    private String tokenAdmin2;
    private String tokenMerchant;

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
        User admin1 = createUser(USER_ADMIN_1, "ADMIN");
        User admin2 = createUser(USER_ADMIN_2, "ADMIN");

        merchant = createMerchant(merchantUser.getId());

        tokenMerchant = jwtUtil.generateToken(
                merchantUser.getId(), merchantUser.getUsername());
        tokenAdmin1 = jwtUtil.generateToken(
                admin1.getId(), admin1.getUsername());
        tokenAdmin2 = jwtUtil.generateToken(
                admin2.getId(), admin2.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 单次审核 ====================

    @Test
    void shouldApprovePendingProduct() throws Exception {

        Long productId = createPendingProduct("S453_APPROVE");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "APPROVED")
                        .param("remark", "审核通过"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals("APPROVED",
                productMapper.selectById(productId).getStatus());
        assertEquals(1L, countSuccessfulAudits(productId));
    }

    @Test
    void shouldRejectPendingProduct() throws Exception {

        Long productId = createPendingProduct("S453_REJECT");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "REJECTED")
                        .param("remark", "信息不完整"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals("REJECTED",
                productMapper.selectById(productId).getStatus());
        assertEquals(1L, countSuccessfulAudits(productId));
    }

    @Test
    void shouldNotAuditApprovedProductAgain() throws Exception {

        Long productId = createProduct("S453_APPROVED", "APPROVED");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "REJECTED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("该商品不是待审核状态，不能重复审核"));

        assertEquals("APPROVED",
                productMapper.selectById(productId).getStatus());
        assertEquals(0L, countSuccessfulAudits(productId));
    }

    @Test
    void shouldNotAuditRejectedProductAgain() throws Exception {

        Long productId = createProduct("S453_REJECTED", "REJECTED");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "APPROVED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        assertEquals("REJECTED",
                productMapper.selectById(productId).getStatus());
        assertEquals(0L, countSuccessfulAudits(productId));
    }

    // ==================== 权限与参数 ====================

    @Test
    void shouldReturn404WhenProductMissing() throws Exception {

        mockMvc.perform(put("/admin/products/99999999/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "APPROVED"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("商品不存在"));
    }

    @Test
    void shouldReturn403WhenNotAdmin() throws Exception {

        Long productId = createPendingProduct("S453_NOT_ADMIN");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenMerchant)
                        .param("status", "APPROVED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权审核商品"));

        assertEquals("PENDING",
                productMapper.selectById(productId).getStatus());
    }

    @Test
    void shouldReturn400WhenAuditStatusInvalid() throws Exception {

        Long productId = createPendingProduct("S453_BAD_STATUS");

        mockMvc.perform(put("/admin/products/" + productId + "/audit")
                        .header("Authorization", "Bearer " + tokenAdmin1)
                        .param("status", "PENDING"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        assertEquals("PENDING",
                productMapper.selectById(productId).getStatus());
        assertEquals(0L, countSuccessfulAudits(productId));
    }

    // ==================== 并发审核 ====================

    @Test
    void shouldAllowOnlyOneConcurrentAuditSuccess() throws Exception {

        Long productId = createPendingProduct("S453_CONCURRENT_RESULT");

        List<AuditOutcome> outcomes = runConcurrentAudits(
                productId, "APPROVED", "REJECTED");

        long successCount = outcomes.stream()
                .filter(outcome -> outcome.success)
                .count();

        assertEquals(1, successCount, "并发审核只能有一个请求成功");

        AuditOutcome failed = outcomes.stream()
                .filter(outcome -> !outcome.success)
                .findFirst()
                .orElseThrow();

        assertTrue(failed.error instanceof BusinessException,
                "失败请求应返回业务异常（400）");

        String finalStatus = productMapper.selectById(productId).getStatus();

        assertTrue("APPROVED".equals(finalStatus)
                        || "REJECTED".equals(finalStatus),
                "最终状态必须是某一次成功审核的结果");

        // 最终状态必须与成功的那个请求一致，不允许被后一个请求覆盖
        AuditOutcome succeeded = outcomes.stream()
                .filter(outcome -> outcome.success)
                .findFirst()
                .orElseThrow();

        assertEquals(succeeded.requestedStatus, finalStatus,
                "最终状态必须等于成功请求的审核结果");

        assertEquals(1L, countSuccessfulAudits(productId),
                "并发审核只能产生一条成功审核记录");
    }

    @Test
    void shouldWriteOnlyOneAuditRecordUnderConcurrency() throws Exception {

        Long productId = createPendingProduct("S453_CONCURRENT_RECORD");

        List<AuditOutcome> outcomes = runConcurrentAudits(
                productId, "REJECTED", "APPROVED");

        assertEquals(1L, outcomes.stream()
                .filter(outcome -> outcome.success).count());

        // 初始的 PENDING 记录 + 唯一一条成功审核记录
        assertEquals(2L, countAllAudits(productId));
        assertEquals(1L, countSuccessfulAudits(productId));
    }

    // ==================== 并发执行辅助 ====================

    private List<AuditOutcome> runConcurrentAudits(
            Long productId,
            String status1,
            String status2) throws Exception {

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);

        try {

            Future<AuditOutcome> first = pool.submit(
                    auditTask(barrier, tokenAdmin1, productId, status1,
                            "并发审核A"));
            Future<AuditOutcome> second = pool.submit(
                    auditTask(barrier, tokenAdmin2, productId, status2,
                            "并发审核B"));

            List<AuditOutcome> outcomes = new ArrayList<>();
            outcomes.add(first.get(15, TimeUnit.SECONDS));
            outcomes.add(second.get(15, TimeUnit.SECONDS));

            return outcomes;

        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<AuditOutcome> auditTask(
            CyclicBarrier barrier,
            String token,
            Long productId,
            String auditStatus,
            String remark) {

        return () -> {
            // 两个线程在栅栏处同时释放，尽量制造真实并发
            barrier.await(10, TimeUnit.SECONDS);

            try {
                productService.auditProduct(
                        token, productId, auditStatus, remark);
                return new AuditOutcome(true, null, auditStatus);
            } catch (Exception ex) {
                return new AuditOutcome(false, ex, auditStatus);
            }
        };
    }

    private static final class AuditOutcome {

        private final boolean success;
        private final Throwable error;
        private final String requestedStatus;

        private AuditOutcome(
                boolean success, Throwable error, String requestedStatus) {
            this.success = success;
            this.error = error;
            this.requestedStatus = requestedStatus;
        }
    }

    // ==================== 测试辅助 ====================

    private Long createPendingProduct(String name) {
        return createProduct(name, "PENDING");
    }

    private Long createProduct(String name, String productStatus) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(categoryId);
        product.setName(name);
        product.setDescription("S4-5-3 审核并发测试商品");
        product.setPrice(new BigDecimal("99.00"));
        product.setStock(10);
        product.setSales(0);
        product.setConditionLevel(VALID_CONDITION);
        product.setNegotiable(1);
        product.setStatus(productStatus);
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        // 模拟发布时写入的待审核记录
        ProductAudit audit = new ProductAudit();
        audit.setProductId(product.getId());
        audit.setAuditStatus("PENDING");
        audit.setAuditRemark("商品已提交，等待管理员审核");
        audit.setCreatedAt(LocalDateTime.now());
        productAuditMapper.insert(audit);

        return product.getId();
    }

    private long countSuccessfulAudits(Long productId) {

        return productAuditMapper.selectCount(
                new LambdaQueryWrapper<ProductAudit>()
                        .eq(ProductAudit::getProductId, productId)
                        .ne(ProductAudit::getAuditStatus, "PENDING"));
    }

    private long countAllAudits(Long productId) {

        return productAuditMapper.selectCount(
                new LambdaQueryWrapper<ProductAudit>()
                        .eq(ProductAudit::getProductId, productId));
    }

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword("$2a$10$S453TestPasswordHashPlaceholder000000000000000000000");
        user.setRealName("S4-5-3 测试用户");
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
        merchant.setShopName("S453 测试店铺");
        merchant.setShopDescription("S4-5-3 审核并发测试商家");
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
                                List.of(USER_MERCHANT,
                                        USER_ADMIN_1, USER_ADMIN_2)));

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
