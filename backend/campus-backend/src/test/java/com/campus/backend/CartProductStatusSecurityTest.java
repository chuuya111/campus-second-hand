package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 购物车商品状态安全测试：服务端必须拒绝已售出、已下架商品，
 * 不依赖前端按钮隐藏。
 *
 * <p>只连接 campus_second_hand_test（TestDatabaseGuardConfig 启动期校验）。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class CartProductStatusSecurityTest {

    private static final String NAME_PREFIX = "S9_CART_STATUS_";
    private static final String USER_BUYER = "s9_cart_status_buyer";
    private static final String USER_MERCHANT = "s9_cart_status_merchant";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private MerchantMapper merchantMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private CartItemMapper cartItemMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User buyer;
    private Merchant merchant;
    private String token;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        buyer = createUser(USER_BUYER);
        User merchantUser = createUser(USER_MERCHANT);

        merchant = new Merchant();
        merchant.setUserId(merchantUser.getId());
        merchant.setShopName("S9 购物车状态店铺");
        merchant.setShopDescription("购物车状态安全测试");
        merchant.setIdCardImage("https://example.com/s9-cart-id.png");
        merchant.setBusinessLicenseImage("https://example.com/s9-cart-license.png");
        merchant.setRealName("S9 购物车店主");
        merchant.setGender("M");
        merchant.setPhone("13900000002");
        merchant.setBankAccount("6222000033334444");
        merchant.setLevel(1);
        merchant.setFeeRate(new BigDecimal("0.05"));
        merchant.setSatisfactionRate(new BigDecimal("100.00"));
        merchant.setCreatedAt(LocalDateTime.now());
        merchant.setAuditStatus("APPROVED");
        merchantMapper.insert(merchant);

        token = jwtUtil.generateToken(buyer.getId(), buyer.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    @Test
    void shouldRejectSoldOutProductWhenAddingToCart() throws Exception {

        Product soldOut = createProduct("SOLD_OUT", "ON_SALE", 0);

        mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + soldOut.getId() + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest());

        assertEquals(0L, countCartItems());
    }

    @Test
    void shouldRejectOffSaleProductWhenAddingToCart() throws Exception {

        Product offSale = createProduct("OFF_SALE", "OFF_SALE", 10);

        mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + offSale.getId() + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest());

        assertEquals(0L, countCartItems());
    }

    @Test
    void shouldStillAllowOnSaleProductWhenAddingToCart() throws Exception {

        Product onSale = createProduct("ON_SALE", "ON_SALE", 10);

        mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + onSale.getId() + ",\"quantity\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertEquals(1L, countCartItems());
    }

    private long countCartItems() {

        Long count = cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId()));

        assertNotNull(count);

        return count;
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword("$2a$10$abcdefghijklmnopqrstuv");
        user.setRealName("S9 购物车测试用户");
        user.setPhone("13900000003");
        user.setEmail(username + "@test.com");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Product createProduct(String suffix, String status, int stock) {

        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setName(NAME_PREFIX + suffix);
        product.setDescription("购物车状态安全测试商品");
        product.setPrice(new BigDecimal("10.00"));
        product.setStock(stock);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus(status);
        product.setDeleted(0);
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product;
    }

    private void cleanTestData() {

        java.util.List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .likeRight(User::getUsername, "s9_cart_status_"));

        java.util.List<Long> userIds = new java.util.ArrayList<>();

        for (User user : users) {
            userIds.add(user.getId());
        }

        if (!userIds.isEmpty()) {
            cartItemMapper.delete(new LambdaQueryWrapper<CartItem>()
                    .in(CartItem::getUserId, userIds));
        }

        productMapper.delete(new LambdaQueryWrapper<Product>()
                .likeRight(Product::getName, NAME_PREFIX));

        merchantMapper.delete(new LambdaQueryWrapper<Merchant>()
                .likeRight(Merchant::getShopName, "S9 购物车状态店铺"));

        userMapper.delete(new LambdaQueryWrapper<User>()
                .likeRight(User::getUsername, "s9_cart_status_"));
    }
}
