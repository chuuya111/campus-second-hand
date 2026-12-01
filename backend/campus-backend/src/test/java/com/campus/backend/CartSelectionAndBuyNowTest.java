package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 购物车选择结算与商品详情立即购买测试（S12）。
 *
 * <p>只连接 campus_second_hand_test（TestDatabaseGuardConfig 启动期校验），
 * 覆盖勾选持久化、批量全选、只结算勾选商品、未勾选拦截、跨用户拦截、
 * 立即购买下单与不自动支付等场景。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class CartSelectionAndBuyNowTest {

    private static final String NAME_PREFIX = "S512_CART_";

    private static final String USER_MERCHANT = "s512_cart_merchant";
    private static final String USER_MERCHANT_B = "s512_cart_merchant_b";
    private static final String USER_BUYER = "s512_cart_buyer";
    private static final String USER_BUYER_2 = "s512_cart_buyer2";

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
    private OrderMapper orderMapper;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private WalletMapper walletMapper;

    @Autowired
    private WalletRecordMapper walletRecordMapper;

    @Autowired
    private PlatformFlowMapper platformFlowMapper;

    @Autowired
    private JwtUtil jwtUtil;

    private MockMvc mockMvc;

    private User buyer;
    private User buyer2;
    private Merchant merchant;
    private Merchant merchantB;

    private String buyerToken;
    private String buyer2Token;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        User merchantUser = createUser(USER_MERCHANT);
        User merchantUserB = createUser(USER_MERCHANT_B);
        buyer = createUser(USER_BUYER);
        buyer2 = createUser(USER_BUYER_2);

        merchant = createMerchant(merchantUser.getId(), "S512 测试店铺A");
        merchantB = createMerchant(merchantUserB.getId(), "S512 测试店铺B");

        buyerToken = jwtUtil.generateToken(buyer.getId(), buyer.getUsername());
        buyer2Token = jwtUtil.generateToken(buyer2.getId(), buyer2.getUsername());
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 单件勾选 ====================

    @Test
    void shouldPersistSingleItemSelection() throws Exception {

        Long productId = createProduct("SELECT_ONE", merchant.getId(), "10.00", 10, "ON_SALE");
        Long cartItemId = addToCart(buyerToken, productId, 2);

        // 默认勾选，金额按服务端价格计算
        mockMvc.perform(get("/cart").header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].selected").value(1))
                .andExpect(jsonPath("$.data.selectedAmount").value(20.00));

        // 取消勾选后刷新仍保持
        mockMvc.perform(put("/cart/items/" + cartItemId + "/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/cart").header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].selected").value(0))
                .andExpect(jsonPath("$.data.selectedQuantity").value(0))
                .andExpect(jsonPath("$.data.selectedAmount").value(0));

        // 重新勾选
        mockMvc.perform(put("/cart/items/" + cartItemId + "/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":1}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/cart").header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].selected").value(1))
                .andExpect(jsonPath("$.data.selectedAmount").value(20.00));
    }

    @Test
    void shouldRejectSelectingOtherUsersCartItem() throws Exception {

        Long productId = createProduct("SELECT_OTHER", merchant.getId(), "10.00", 10, "ON_SALE");
        Long otherCartItemId = addToCart(buyer2Token, productId, 1);

        mockMvc.perform(put("/cart/items/" + otherCartItemId + "/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("无权操作他人的购物车商品"));

        assertEquals(1, cartItemMapper.selectById(otherCartItemId).getSelected());
    }

    // ==================== 批量全选 ====================

    @Test
    void shouldSelectAllAndCancelAllAtomically() throws Exception {

        Long first = createProduct("ALL_A", merchant.getId(), "10.00", 10, "ON_SALE");
        Long second = createProduct("ALL_B", merchant.getId(), "20.00", 10, "ON_SALE");

        addToCart(buyerToken, first, 1);
        addToCart(buyerToken, second, 2);

        // 先全部取消
        mockMvc.perform(put("/cart/items/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(2));

        assertEquals(0L, countSelectedItems(buyer.getId()));

        // 全选
        mockMvc.perform(put("/cart/items/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(2));

        assertEquals(2L, countSelectedItems(buyer.getId()));

        mockMvc.perform(get("/cart").header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selectedQuantity").value(3))
                .andExpect(jsonPath("$.data.selectedAmount").value(50.00));
    }

    @Test
    void shouldRejectBatchSelectWhenAnyItemNotOwned() throws Exception {

        Long ownProduct = createProduct("BATCH_OWN", merchant.getId(), "10.00", 10, "ON_SALE");
        Long otherProduct = createProduct("BATCH_OTHER", merchant.getId(), "10.00", 10, "ON_SALE");

        Long ownCartItemId = addToCart(buyerToken, ownProduct, 1);
        Long otherCartItemId = addToCart(buyer2Token, otherProduct, 1);

        // 只传他人记录
        mockMvc.perform(put("/cart/items/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemIds\":[" + otherCartItemId + "],\"selected\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("购物车商品不存在或不属于当前用户"));

        // 混合本人与他人的记录：整体拒绝，本人记录不得被部分更新
        mockMvc.perform(put("/cart/items/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemIds\":[" + ownCartItemId + ","
                                + otherCartItemId + "],\"selected\":0}"))
                .andExpect(status().isBadRequest());

        assertEquals(1, cartItemMapper.selectById(ownCartItemId).getSelected(),
                "批量勾选失败时不得部分更新");
        assertEquals(1, cartItemMapper.selectById(otherCartItemId).getSelected());
    }

    // ==================== 选择结算 ====================

    @Test
    void shouldSettleOnlySelectedItemsAndKeepUnselected() throws Exception {

        Long selectedProduct = createProduct(
                "SETTLE_SELECTED", merchant.getId(), "10.00", 10, "ON_SALE");
        Long unselectedProduct = createProduct(
                "SETTLE_UNSELECTED", merchant.getId(), "20.00", 10, "ON_SALE");

        Long selectedCartItemId = addToCart(buyerToken, selectedProduct, 2);
        Long unselectedCartItemId = addToCart(buyerToken, unselectedProduct, 1);

        // 取消第二件商品的勾选
        mockMvc.perform(put("/cart/items/" + unselectedCartItemId + "/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":0}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalAmount").value(20.00))
                .andExpect(jsonPath("$.data.merchantOrders.length()").value(1))
                .andExpect(jsonPath("$.data.merchantOrders[0].items.length()").value(1))
                .andExpect(jsonPath("$.data.merchantOrders[0].items[0].productId")
                        .value(selectedProduct.intValue()));

        // 已结算记录移除，未勾选记录保留
        assertNull(cartItemMapper.selectById(selectedCartItemId));
        assertEquals(0, cartItemMapper.selectById(unselectedCartItemId).getSelected(),
                "未勾选记录必须保留且保持未勾选");

        // 未勾选商品库存不得变化
        assertEquals(10, productMapper.selectById(unselectedProduct).getStock());
        assertEquals(8, productMapper.selectById(selectedProduct).getStock());
    }

    @Test
    void shouldRejectUnselectedCartItemIds() throws Exception {

        Long productId = createProduct("REJECT_UNSELECTED", merchant.getId(), "10.00", 10, "ON_SALE");
        Long cartItemId = addToCart(buyerToken, productId, 1);

        mockMvc.perform(put("/cart/items/" + cartItemId + "/select")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"selected\":0}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":[" + cartItemId + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("购物车商品未勾选，无法结算"));

        assertEquals(0L, countOrders());
        assertEquals(10, productMapper.selectById(productId).getStock());
        assertEquals(1L, cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId())));
    }

    @Test
    void shouldRejectSettlingOtherUsersCartItem() throws Exception {

        Long productId = createProduct("SETTLE_OTHER", merchant.getId(), "10.00", 10, "ON_SALE");
        Long otherCartItemId = addToCart(buyer2Token, productId, 1);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":[" + otherCartItemId + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("购物车记录不存在或不属于当前用户"));

        assertEquals(0L, countOrders());
        assertEquals(10, productMapper.selectById(productId).getStock());
    }

    @Test
    void shouldRejectOrderWhenStockInsufficient() throws Exception {

        Long productId = createProduct("SETTLE_STOCK", merchant.getId(), "10.00", 2, "ON_SALE");
        Long cartItemId = addToCart(buyerToken, productId, 2);

        // 下单前库存被其他订单占用
        Product update = new Product();
        update.setId(productId);
        update.setStock(1);
        productMapper.updateById(update);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":[" + cartItemId + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S512_CART_SETTLE_STOCK」库存不足，仅剩 1 件"));

        assertEquals(0L, countOrders());
        assertEquals(1, productMapper.selectById(productId).getStock());
    }

    @Test
    void shouldRejectOrderWhenProductOffSale() throws Exception {

        Long productId = createProduct("SETTLE_OFF", merchant.getId(), "10.00", 10, "ON_SALE");
        Long cartItemId = addToCart(buyerToken, productId, 1);

        Product update = new Product();
        update.setId(productId);
        update.setStatus("OFF_SALE");
        productMapper.updateById(update);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cartItemIds\":[" + cartItemId + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S512_CART_SETTLE_OFF」已下架，无法下单"));

        assertEquals(0L, countOrders());
    }

    @Test
    void shouldSplitCartOrderByMerchant() throws Exception {

        Long productA = createProduct("SPLIT_A", merchant.getId(), "10.00", 10, "ON_SALE");
        Long productB = createProduct("SPLIT_B", merchantB.getId(), "30.00", 10, "ON_SALE");

        addToCart(buyerToken, productA, 1);
        addToCart(buyerToken, productB, 2);

        mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(70.00))
                .andExpect(jsonPath("$.data.merchantOrders.length()").value(2));
    }

    // ==================== 立即购买 ====================

    @Test
    void shouldCreateOrderWithoutCart() throws Exception {

        Long productId = createProduct("BUY_NOW_OK", merchant.getId(), "25.50", 10, "ON_SALE");

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalAmount").value(51.00))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.merchantOrders.length()").value(1));

        // 不经过购物车，不产生购物车记录
        assertEquals(0L, cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, buyer.getId())));

        assertEquals(8, productMapper.selectById(productId).getStock());
        assertEquals(1L, countOrders());
    }

    @Test
    void shouldNotAutoPayAfterBuyNow() throws Exception {

        Long productId = createProduct("BUY_NOW_PAY", merchant.getId(), "40.00", 10, "ON_SALE");

        MvcResult result = mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":1}"))
                .andExpect(status().isOk())
                .andReturn();

        Number orderIdValue = JsonPath.read(
                result.getResponse().getContentAsString(), "$.data.orderId");
        long orderId = orderIdValue.longValue();

        Order order = orderMapper.selectById(orderId);

        assertEquals("PENDING", order.getStatus());
        assertNull(order.getPaidAt(), "创建订单不得自动支付");

        Wallet wallet = walletMapper.selectByUserId(buyer.getId());
        assertTrue(wallet == null || wallet.getBalance().compareTo(BigDecimal.ZERO) == 0,
                "创建订单不得扣减钱包余额");

        assertEquals(0L, walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getUserId, buyer.getId())));

        assertEquals(0L, platformFlowMapper.selectCount(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId)));
    }

    @Test
    void shouldValidateBuyNowQuantity() throws Exception {

        Long productId = createProduct("BUY_NOW_QTY", merchant.getId(), "10.00", 5, "ON_SALE");

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("购买数量必须大于0"));

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":1000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("单个商品最多只能购买 999 件"));

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("商品ID不能为空"));

        assertEquals(0L, countOrders());
        assertEquals(5, productMapper.selectById(productId).getStock());
    }

    @Test
    void shouldRejectBuyNowWhenStockInsufficient() throws Exception {

        Long productId = createProduct("BUY_NOW_STOCK", merchant.getId(), "10.00", 2, "ON_SALE");

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S512_CART_BUY_NOW_STOCK」库存不足，仅剩 2 件"));

        assertEquals(0L, countOrders());
        assertEquals(2, productMapper.selectById(productId).getStock());
    }

    @Test
    void shouldRejectBuyNowWhenProductOffSale() throws Exception {

        Long productId = createProduct("BUY_NOW_OFF", merchant.getId(), "10.00", 10, "OFF_SALE");

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("商品「S512_CART_BUY_NOW_OFF」已下架，无法下单"));

        assertEquals(0L, countOrders());
    }

    @Test
    void shouldRejectBuyNowWhenProductMissing() throws Exception {

        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":999999999,\"quantity\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("商品不存在"));

        assertEquals(0L, countOrders());
    }

    @Test
    void shouldUseServerPriceInsteadOfClientPrice() throws Exception {

        Long productId = createProduct("BUY_NOW_PRICE", merchant.getId(), "66.00", 10, "ON_SALE");

        // 请求体中故意附加伪造价格字段，后端必须忽略
        mockMvc.perform(post("/orders/buy-now")
                        .header("Authorization", "Bearer " + buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":1,\"price\":0.01,\"totalAmount\":0.01}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmount").value(66.00));

        Order order = orderMapper.selectList(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getUserId, buyer.getId()))
                .get(0);

        assertEquals(0, new BigDecimal("66.00").compareTo(order.getTotalAmount()));
    }

    // ==================== 测试辅助 ====================

    private long countSelectedItems(Long userId) {
        return cartItemMapper.selectCount(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .eq(CartItem::getSelected, 1));
    }

    private long countOrders() {

        List<Long> userIds = testUserIds();

        if (userIds.isEmpty()) {
            return 0L;
        }

        return orderMapper.selectCount(
                new LambdaQueryWrapper<Order>()
                        .in(Order::getUserId, userIds));
    }

    private Long addToCart(String token, Long productId, int quantity) throws Exception {

        MvcResult result = mockMvc.perform(post("/cart/items")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId
                                + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk())
                .andReturn();

        return ((Number) JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.id")).longValue();
    }

    private Long createProduct(
            String suffix,
            Long merchantId,
            String price,
            int stock,
            String productStatus) {

        Product product = new Product();
        product.setMerchantId(merchantId);
        product.setName(NAME_PREFIX + suffix);
        product.setDescription("S12 购物车与立即购买测试商品");
        product.setPrice(new BigDecimal(price));
        product.setStock(stock);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus(productStatus);
        product.setDeleted(0);
        product.setCreatedAt(LocalDateTime.now());

        productMapper.insert(product);

        return product.getId();
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword("$2a$10$abcdefghijklmnopqrstuv");
        user.setRealName("S12 购物车测试用户");
        user.setPhone("13800000000");
        user.setEmail(username + "@test.com");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(Long userId, String shopName) {

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setShopName(shopName);
        merchant.setShopDescription("S12 购物车测试商家");
        merchant.setIdCardImage("https://example.com/s12-id.png");
        merchant.setBusinessLicenseImage("https://example.com/s12-license.png");
        merchant.setLevel(1);
        merchant.setFeeRate(new BigDecimal("0.05"));
        merchant.setSatisfactionRate(new BigDecimal("100.00"));
        merchant.setCreatedAt(LocalDateTime.now());
        merchant.setAuditStatus("APPROVED");

        merchantMapper.insert(merchant);

        return merchant;
    }

    private List<Long> testUserIds() {

        List<Long> userIds = new ArrayList<>();

        for (User user : userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .likeRight(User::getUsername, "s512_cart_"))) {
            userIds.add(user.getId());
        }

        return userIds;
    }

    private void cleanTestData() {

        List<Long> userIds = testUserIds();

        if (!userIds.isEmpty()) {

            List<Long> orderIds = new ArrayList<>();

            for (Order order : orderMapper.selectList(
                    new LambdaQueryWrapper<Order>()
                            .in(Order::getUserId, userIds))) {
                orderIds.add(order.getId());
            }

            if (!orderIds.isEmpty()) {

                List<Long> merchantOrderIds = new ArrayList<>();

                for (MerchantOrder merchantOrder : merchantOrderMapper.selectList(
                        new LambdaQueryWrapper<MerchantOrder>()
                                .in(MerchantOrder::getOrderId, orderIds))) {
                    merchantOrderIds.add(merchantOrder.getId());
                }

                if (!merchantOrderIds.isEmpty()) {
                    orderItemMapper.delete(
                            new LambdaQueryWrapper<OrderItem>()
                                    .in(OrderItem::getMerchantOrderId, merchantOrderIds));
                    merchantOrderMapper.deleteBatchIds(merchantOrderIds);
                }

                platformFlowMapper.delete(
                        new LambdaQueryWrapper<PlatformFlow>()
                                .in(PlatformFlow::getOrderId, orderIds));

                orderMapper.deleteBatchIds(orderIds);
            }

            walletRecordMapper.delete(
                    new LambdaQueryWrapper<WalletRecord>()
                            .in(WalletRecord::getUserId, userIds));

            cartItemMapper.delete(
                    new LambdaQueryWrapper<CartItem>()
                            .in(CartItem::getUserId, userIds));
        }

        productMapper.delete(
                new LambdaQueryWrapper<Product>()
                        .likeRight(Product::getName, NAME_PREFIX));

        List<Long> merchantUserIds = new ArrayList<>();

        for (User user : userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .likeRight(User::getUsername, "s512_cart_"))) {
            merchantUserIds.add(user.getId());
        }

        if (!merchantUserIds.isEmpty()) {
            merchantMapper.delete(
                    new LambdaQueryWrapper<Merchant>()
                            .in(Merchant::getUserId, merchantUserIds));
            userMapper.delete(
                    new LambdaQueryWrapper<User>()
                            .in(User::getId, merchantUserIds));
        }
    }
}
