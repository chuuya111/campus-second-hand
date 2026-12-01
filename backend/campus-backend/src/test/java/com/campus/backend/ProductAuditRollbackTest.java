package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductAuditMapper;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * 商品审核事务回滚测试（S4-5-3）
 * 审核记录写入失败时，商品状态的条件更新必须回滚
 */
@SpringBootTest
@ActiveProfiles("test")
class ProductAuditRollbackTest {

    private static final String NAME_PREFIX = "S453R_";

    private static final String USER_MERCHANT = "s453r_merchant";
    private static final String USER_ADMIN = "s453r_admin";

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    @Autowired
    private ProductService productService;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    @Autowired
    private JwtUtil jwtUtil;

    /**
     * 仅替换审核记录 Mapper，商品状态更新仍走真实数据库与事务
     */
    @MockitoBean
    private ProductAuditMapper productAuditMapper;

    private Long productId;

    private String adminToken;

    @BeforeEach
    void setUp() {

        cleanTestData();

        Category category = categoryMapper.selectOne(
                new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, 1)
                        .orderByAsc(Category::getId)
                        .last("LIMIT 1"));

        assertNotNull(category, "测试需要至少一个启用状态商品分类");

        User merchantUser = createUser(USER_MERCHANT, "USER");
        User adminUser = createUser(USER_ADMIN, "ADMIN");

        Merchant merchant = createMerchant(merchantUser.getId());

        adminToken = jwtUtil.generateToken(
                adminUser.getId(), adminUser.getUsername());

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(category.getId());
        product.setName(NAME_PREFIX + "PENDING");
        product.setDescription("S4-5-3 事务回滚测试商品");
        product.setPrice(new BigDecimal("99.00"));
        product.setStock(10);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(1);
        product.setStatus("PENDING");
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        productId = product.getId();
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    @Test
    void shouldRollbackProductStatusWhenAuditInsertFails() {

        doThrow(new RuntimeException("模拟审核记录写入失败"))
                .when(productAuditMapper)
                .insert(any(ProductAudit.class));

        assertThrows(RuntimeException.class, () ->
                productService.auditProduct(
                        adminToken, productId, "APPROVED", "回滚测试"));

        // 审核记录写入失败，商品状态必须回滚为 PENDING
        assertEquals("PENDING",
                productMapper.selectById(productId).getStatus());
    }

    // ==================== 测试辅助 ====================

    private User createUser(String username, String role) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("S4-5-3 回滚测试用户");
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
        merchant.setShopName("S453R 测试店铺");
        merchant.setShopDescription("S4-5-3 回滚测试商家");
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
