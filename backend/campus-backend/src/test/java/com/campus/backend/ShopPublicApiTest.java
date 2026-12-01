package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.Review;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.ReviewMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第九阶段：店铺主页、公开店铺评价与在售商品接口测试。
 *
 * <p>覆盖店铺公开信息、商家状态判定、A9 评价类型隔离、
 * APPROVED/PENDING/REJECTED 退货口径、无评价空值、评价与商品分页、
 * 稳定排序、商品可见性、隐私字段与异常参数。</p>
 *
 * <p>只连接 campus_second_hand_test（TestDatabaseGuardConfig 启动期校验），
 * 所有数据使用 S9_SHOP_ 前缀并在前后清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class ShopPublicApiTest {

    private static final String NAME_PREFIX = "S9_SHOP_";

    private static final String USER_MERCHANT_A = "s9_shop_merchant_a";
    private static final String USER_MERCHANT_B = "s9_shop_merchant_b";
    private static final String USER_BUYER = "s9_shop_buyer";
    private static final String USER_PENDING = "s9_shop_pending";
    private static final String USER_REJECTED = "s9_shop_rejected";

    private static final String TYPE_BUYER = "BUYER_TO_SELLER";
    private static final String TYPE_MERCHANT = "MERCHANT_TO_BUYER";

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    private static final AtomicLong SEQ = new AtomicLong();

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
    private OrderMapper orderMapper;

    @Autowired
    private MerchantOrderMapper merchantOrderMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private ReviewMapper reviewMapper;

    @Autowired
    private ReturnRequestMapper returnRequestMapper;

    private MockMvc mockMvc;

    private User merchantUserA;
    private User merchantUserB;
    private User buyerUser;
    private User pendingUser;
    private User rejectedUser;

    private Merchant merchantA;
    private Merchant merchantB;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanTestData();

        merchantUserA = createUser(USER_MERCHANT_A);
        merchantUserB = createUser(USER_MERCHANT_B);
        buyerUser = createUser(USER_BUYER);
        pendingUser = createUser(USER_PENDING);
        rejectedUser = createUser(USER_REJECTED);

        merchantA = createMerchant(merchantUserA.getId(),
                "S9 公开店铺A", 3, "APPROVED");
        merchantB = createMerchant(merchantUserB.getId(),
                "S9 公开店铺B", 1, "APPROVED");
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 1. 正常店铺信息 ====================

    @Test
    void shouldReturnPublicShopInfoWithA9Stats() throws Exception {

        createProduct("INFO_ON_1", "10.00", "ON_SALE", 0);
        createProduct("INFO_ON_2", "20.00", "ON_SALE", 0);
        // 非在售商品不计入在售数量
        createProduct("INFO_PENDING", "30.00", "PENDING", 0);

        Product p1 = productByName(NAME_PREFIX + "INFO_ON_1");

        createReview(p1, merchantUserA.getId(), TYPE_BUYER, 5, null,
                LocalDateTime.now().minusMinutes(4));
        createReview(p1, merchantUserA.getId(), TYPE_BUYER, 4, null,
                LocalDateTime.now().minusMinutes(3));
        createReview(p1, merchantUserA.getId(), TYPE_BUYER, 3, null,
                LocalDateTime.now().minusMinutes(2));
        // 已通过退货：不计入有效统计
        createReview(p1, merchantUserA.getId(), TYPE_BUYER, 5, "APPROVED",
                LocalDateTime.now().minusMinutes(1));

        MvcResult result = mockMvc.perform(get("/shops/" + merchantA.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.shopName").value("S9 公开店铺A"))
                .andExpect(jsonPath("$.data.shopDescription")
                        .value("S9 店铺简介"))
                .andExpect(jsonPath("$.data.level").value(3))
                .andExpect(jsonPath("$.data.reviewCount").value(4))
                .andExpect(jsonPath("$.data.validReviewCount").value(3))
                .andExpect(jsonPath("$.data.onSaleProductCount").value(2))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertEquals(66.67, number(body, "$.data.positiveRate"), 0.001);
        assertEquals(4.00, number(body, "$.data.averageRating"), 0.001);
        assertEquals(80.00, number(body, "$.data.satisfactionRate"), 0.001);
        assertFalse(body.contains("feeRate"));
    }

    // ==================== 2. 不存在的商家 ====================

    @Test
    void shouldReturn404ForMissingMerchant() throws Exception {

        mockMvc.perform(get("/shops/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    // ==================== 3. 不允许公开展示的商家状态 ====================

    @Test
    void shouldReturn404ForNonApprovedMerchant() throws Exception {

        Merchant pending = createMerchant(
                pendingUser.getId(), "S9 待审核店铺", 1, "PENDING");
        Merchant rejected = createMerchant(
                rejectedUser.getId(), "S9 已拒绝店铺", 1, "REJECTED");

        mockMvc.perform(get("/shops/" + pending.getId()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/shops/" + rejected.getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldNormalizeShopProductStatus() throws Exception {

        Product onSale = createProduct("NORM_ON", "10.00", "ON_SALE", 0);

        Product sold = createProduct("NORM_SOLD", "20.00", "ON_SALE", 0);
        sold.setStock(0);
        productMapper.updateById(sold);

        // 未传、空串、仅空格都按默认 ON_SALE 处理
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].product.id").value(onSale.getId()));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].product.id").value(onSale.getId()));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].product.id").value(onSale.getId()));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "on_sale"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].product.id").value(onSale.getId()));

        // 小写与首尾空格都能命中 SOLD，且只返回库存为 0 的商品
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "sold"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].product.id").value(sold.getId()));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", " SOLD "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].product.id").value(sold.getId()));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "off_sale"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "PENDING"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldHideProductsOfNonApprovedMerchant() throws Exception {

        Merchant pending = createMerchant(
                pendingUser.getId(), "S9 待审核商品店铺", 1, "PENDING");

        Product pendingProduct = createProductForMerchant(
                "PENDING_MERCHANT", pending.getId(), "10.00", "ON_SALE", 0);

        mockMvc.perform(get("/shops/" + pending.getId() + "/products"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/products/" + pendingProduct.getId()))
                .andExpect(status().isNotFound());
    }

    // ==================== 4. 只返回买家评价商家的记录 ====================

    @Test
    void shouldReturnOnlyBuyerToSellerReviews() throws Exception {

        Product product = createProduct("TYPE_ONLY", "10.00", "ON_SALE", 0);

        createReview(product, merchantUserA.getId(), TYPE_BUYER, 5, null,
                LocalDateTime.now().minusMinutes(2));
        createReview(product, merchantUserA.getId(), TYPE_BUYER, 4, null,
                LocalDateTime.now().minusMinutes(1));
        createReview(product, buyerUser.getId(), TYPE_MERCHANT, 1, null,
                LocalDateTime.now());

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(2))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        // 商家评价买家的内容不得出现在店铺公开评价中
        assertFalse(body.contains("MERCHANT_TO_BUYER"));
    }

    // ==================== 5. 不混入其他商家评价 ====================

    @Test
    void shouldNotMixOtherMerchantReviews() throws Exception {

        Product productA = createProduct("MIX_A", "10.00", "ON_SALE", 0);
        Product productB = createProductForMerchant(
                "MIX_B", merchantB.getId(), "10.00", "ON_SALE", 0);

        createReview(productA, merchantUserA.getId(), TYPE_BUYER, 5, null,
                LocalDateTime.now().minusMinutes(1));
        createReview(productB, merchantUserB.getId(), TYPE_BUYER, 3, null,
                LocalDateTime.now());

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].rating").value(5))
                .andReturn();

        assertEquals(1, ids(result, "$.data.list[*].id").size());
    }

    // ==================== 6. 商家评价买家绝不公开 ====================

    @Test
    void shouldNotPublicizeMerchantToBuyerReviews() throws Exception {

        Product product = createProduct("MTB_ONLY", "10.00", "ON_SALE", 0);

        createReview(product, buyerUser.getId(), TYPE_MERCHANT, 5, null,
                LocalDateTime.now());

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0))
                .andExpect(jsonPath("$.data.validReviewCount").value(0));
    }

    // ==================== 7. APPROVED 退货：展示标记且排除统计 ====================

    @Test
    void shouldMarkApprovedReturnReviewAndExcludeFromStats() throws Exception {

        Product product = createProduct("APPROVED_RET", "10.00", "ON_SALE", 0);

        Long refundedId = createReview(product, merchantUserA.getId(),
                TYPE_BUYER, 5, "APPROVED",
                LocalDateTime.now().minusMinutes(2));
        Long validId = createReview(product, merchantUserA.getId(),
                TYPE_BUYER, 4, null,
                LocalDateTime.now().minusMinutes(1));

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.validReviewCount").value(1))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertEquals(100.00, number(body, "$.data.positiveRate"), 0.001);
        assertEquals(4.00, number(body, "$.data.averageRating"), 0.001);
        assertEquals(80.00, number(body, "$.data.satisfactionRate"), 0.001);

        List<java.util.Map<String, Object>> rows = JsonPath.read(
                body, "$.data.list");

        boolean refundedChecked = false;
        boolean validChecked = false;

        for (java.util.Map<String, Object> row : rows) {

            long id = ((Number) row.get("id")).longValue();

            if (id == refundedId.longValue()) {
                assertEquals(Boolean.FALSE, row.get("valid"));
                assertEquals(Boolean.TRUE, row.get("refunded"));
                refundedChecked = true;
            }

            if (id == validId.longValue()) {
                assertEquals(Boolean.TRUE, row.get("valid"));
                assertEquals(Boolean.FALSE, row.get("refunded"));
                validChecked = true;
            }
        }

        assertTrue(refundedChecked);
        assertTrue(validChecked);
    }

    // ==================== 8. PENDING / REJECTED 退货沿用 A9 规则 ====================

    @Test
    void shouldFollowA9RulesForPendingAndRejectedReturns() throws Exception {

        Product product = createProduct("PENDING_RET", "10.00", "ON_SALE", 0);

        createReview(product, merchantUserA.getId(), TYPE_BUYER, 5, "PENDING",
                LocalDateTime.now().minusMinutes(3));
        createReview(product, merchantUserA.getId(), TYPE_BUYER, 3, "REJECTED",
                LocalDateTime.now().minusMinutes(2));

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.validReviewCount").value(2))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertEquals(50.00, number(body, "$.data.positiveRate"), 0.001);
        assertEquals(4.00, number(body, "$.data.averageRating"), 0.001);

        // PENDING / REJECTED 均不是退款交易
        List<Boolean> refunded = JsonPath.read(body,
                "$.data.list[*].refunded");
        assertTrue(refunded.stream().noneMatch(Boolean.TRUE::equals));
    }

    // ==================== 9. 无评价商家空值统计 ====================

    @Test
    void shouldReturnNullStatsForMerchantWithoutReviews() throws Exception {

        createProduct("NO_REVIEW", "10.00", "ON_SALE", 0);

        MvcResult info = mockMvc.perform(get("/shops/" + merchantA.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewCount").value(0))
                .andExpect(jsonPath("$.data.validReviewCount").value(0))
                .andExpect(jsonPath("$.data.onSaleProductCount").value(1))
                .andReturn();

        String infoBody = info.getResponse().getContentAsString();

        assertNull(JsonPath.read(infoBody, "$.data.positiveRate"));
        assertNull(JsonPath.read(infoBody, "$.data.averageRating"));
        assertNull(JsonPath.read(infoBody, "$.data.satisfactionRate"));

        MvcResult reviews = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0))
                .andReturn();

        String reviewBody = reviews.getResponse().getContentAsString();

        assertNull(JsonPath.read(reviewBody, "$.data.positiveRate"));
        assertNull(JsonPath.read(reviewBody, "$.data.averageRating"));
        assertNull(JsonPath.read(reviewBody, "$.data.satisfactionRate"));
    }

    // ==================== 10. 评价分页默认值与上限 ====================

    @Test
    void shouldApplyReviewPaginationDefaultsAndLimit() throws Exception {

        Product product = createProduct("REVIEW_PAGE", "10.00", "ON_SALE", 0);

        for (int i = 0; i < 12; i++) {
            createReview(product, merchantUserA.getId(), TYPE_BUYER, 5, null,
                    LocalDateTime.now().minusMinutes(12 - i));
        }

        // 默认 page=1, size=10
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.list.length()").value(10));

        // 超过 50 截断为 50
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/reviews")
                        .param("page", "1")
                        .param("size", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.list.length()").value(12));

        // page<1 归一为第 1 页
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/reviews")
                        .param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.list.length()").value(10));
    }

    // ==================== 11. 评价排序稳定（时间倒序 + id 倒序） ====================

    @Test
    void shouldKeepReviewOrderStableAcrossPages() throws Exception {

        Product product = createProduct("REVIEW_ORDER", "10.00", "ON_SALE", 0);

        LocalDateTime sameTime = LocalDateTime.now().minusMinutes(5);

        Long first = createReview(product, merchantUserA.getId(), TYPE_BUYER,
                5, null, sameTime);
        Long second = createReview(product, merchantUserA.getId(), TYPE_BUYER,
                4, null, sameTime);
        Long third = createReview(product, merchantUserA.getId(), TYPE_BUYER,
                3, null, sameTime);

        MvcResult page1 = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews")
                                .param("page", "1")
                                .param("size", "2"))
                .andExpect(status().isOk())
                .andReturn();

        MvcResult page2 = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews")
                                .param("page", "2")
                                .param("size", "2"))
                .andExpect(status().isOk())
                .andReturn();

        List<Long> ids1 = ids(page1, "$.data.list[*].id");
        List<Long> ids2 = ids(page2, "$.data.list[*].id");

        // 同一时间按 id 倒序
        assertEquals(List.of(third, second), ids1);
        assertEquals(List.of(first), ids2);

        List<Long> all = new ArrayList<>(ids1);
        all.addAll(ids2);

        assertEquals(3, all.size());
        assertEquals(3, all.stream().distinct().count());
    }

    // ==================== 12. 店铺商品仅本商家 ====================

    @Test
    void shouldReturnOnlyOwnMerchantProducts() throws Exception {

        Product own1 = createProduct("OWN_1", "10.00", "ON_SALE", 0);
        Product own2 = createProduct("OWN_2", "20.00", "ON_SALE", 0);
        createProductForMerchant("OTHER_1", merchantB.getId(),
                "30.00", "ON_SALE", 0);

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andReturn();

        List<Long> ids = ids(result, "$.data.records[*].product.id");

        assertEquals(2, ids.size());
        assertTrue(ids.containsAll(List.of(own1.getId(), own2.getId())));
    }

    // ==================== 13. 非在售/已删除商品不展示 ====================

    @Test
    void shouldHidePendingOffSaleAndDeletedProducts() throws Exception {

        Product onSale = createProduct("VIS_ON", "10.00", "ON_SALE", 0);
        createProduct("VIS_PENDING", "10.00", "PENDING", 0);
        createProduct("VIS_OFF", "10.00", "OFF_SALE", 0);
        createProduct("VIS_DELETED", "10.00", "ON_SALE", 1);

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();

        assertEquals(List.of(onSale.getId()),
                ids(result, "$.data.records[*].product.id"));
    }

    @Test
    void shouldFilterShopProductsBySaleStatus() throws Exception {

        Product onSale = createProduct("STATUS_ON", "10.00", "ON_SALE", 0);

        Product sold = createProduct("STATUS_SOLD", "20.00", "ON_SALE", 0);
        sold.setStock(0);
        productMapper.updateById(sold);

        Product offSale = createProduct("STATUS_OFF", "30.00", "OFF_SALE", 0);

        // 默认只返回在售且有库存的商品
        MvcResult defaultResult = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();

        assertEquals(List.of(onSale.getId()),
                ids(defaultResult, "$.data.records[*].product.id"));

        // 已售出：在售但库存为 0
        MvcResult soldResult = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products")
                                .param("status", "SOLD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();

        assertEquals(List.of(sold.getId()),
                ids(soldResult, "$.data.records[*].product.id"));

        // 已下架
        MvcResult offResult = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products")
                                .param("status", "OFF_SALE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andReturn();

        assertEquals(List.of(offSale.getId()),
                ids(offResult, "$.data.records[*].product.id"));

        // 非白名单状态拒绝
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("status", "PENDING"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldAllowBuyerDetailForOffSaleButRejectPending() throws Exception {

        Product offSale = createProduct("DETAIL_OFF", "10.00", "OFF_SALE", 0);
        Product pending = createProduct("DETAIL_PENDING", "20.00", "PENDING", 0);

        mockMvc.perform(get("/products/" + offSale.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.product.id").value(offSale.getId()))
                .andExpect(jsonPath("$.data.product.status").value("OFF_SALE"));

        mockMvc.perform(get("/products/" + pending.getId()))
                .andExpect(status().isNotFound());
    }

    // ==================== 14. 商品分页默认值与上限 ====================
    @Test
    void shouldApplyProductPaginationDefaultsAndLimit() throws Exception {

        for (int i = 0; i < 12; i++) {
            createProduct("PRODUCT_PAGE_" + i, "10.00", "ON_SALE", 0);
        }

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10))
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(10));

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("size", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.records.length()").value(12));

        // 页码小于 1 由后端拒绝
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("page", "0"))
                .andExpect(status().isBadRequest());
    }

    // ==================== 15. 无在售商品空状态 ====================

    @Test
    void shouldReturnEmptyProductListWhenNoOnSaleProduct() throws Exception {

        createProduct("EMPTY_OFF", "10.00", "OFF_SALE", 0);

        MvcResult result = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0))
                .andExpect(jsonPath("$.data.records.length()").value(0))
                .andReturn();

        assertEquals(0, ids(result, "$.data.records[*].product.id").size());

        mockMvc.perform(get("/shops/" + merchantA.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onSaleProductCount").value(0));
    }

    // ==================== 16. 公开接口不泄漏隐私字段 ====================

    @Test
    void shouldNotLeakPrivateFieldsInPublicResponses() throws Exception {

        Product product = createProduct("PRIVACY", "10.00", "ON_SALE", 0);

        createReview(product, merchantUserA.getId(), TYPE_BUYER, 5, null,
                LocalDateTime.now());

        String info = mockMvc.perform(get("/shops/" + merchantA.getId()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String reviews = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/reviews"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String products = mockMvc.perform(
                        get("/shops/" + merchantA.getId() + "/products"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String body : List.of(info, reviews, products)) {

            for (String field : List.of(
                    "feeRate",
                    "realName",
                    "phone",
                    "bankAccount",
                    "userId",
                    "idCardImage",
                    "businessLicenseImage",
                    "gender",
                    "auditStatus",
                    "reviewerId",
                    "revieweeId",
                    "reviewType",
                    "orderItemId",
                    "merchantOrderId")) {

                assertFalse(body.contains("\"" + field + "\""),
                        "公开响应不应包含字段：" + field);
            }
        }

        // 评价人必须脱敏
        assertTrue(reviews.contains("***"));
    }

    // ==================== 17. 异常参数处理 ====================

    @Test
    void shouldHandleInvalidParameters() throws Exception {

        // 非数字商家 ID
        mockMvc.perform(get("/shops/abc"))
                .andExpect(status().isBadRequest());

        // 负数商家 ID 视为不存在
        mockMvc.perform(get("/shops/-1"))
                .andExpect(status().isNotFound());

        // 分页参数类型错误
        mockMvc.perform(get("/shops/" + merchantA.getId() + "/reviews")
                        .param("size", "abc"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/shops/" + merchantA.getId() + "/products")
                        .param("page", "abc"))
                .andExpect(status().isBadRequest());
    }

    // ==================== 测试辅助 ====================

    private double number(String body, String path) {
        Number value = JsonPath.read(body, path);
        return value.doubleValue();
    }

    private List<Long> ids(MvcResult result, String path) throws Exception {

        List<?> values = JsonPath.read(
                result.getResponse().getContentAsString(), path);

        List<Long> ids = new ArrayList<>();

        for (Object value : values) {
            ids.add(((Number) value).longValue());
        }

        return ids;
    }

    private Product productByName(String name) {

        return productMapper.selectOne(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getName, name));
    }

    private Product createProduct(
            String suffix,
            String price,
            String status,
            int deleted) {

        return createProductForMerchant(
                suffix, merchantA.getId(), price, status, deleted);
    }

    private Product createProductForMerchant(
            String suffix,
            Long merchantId,
            String price,
            String status,
            int deleted) {

        Product product = new Product();
        product.setMerchantId(merchantId);
        product.setName(NAME_PREFIX + suffix);
        product.setDescription("第九阶段店铺主页测试商品");
        product.setPrice(new BigDecimal(price));
        product.setStock(100);
        product.setSales(0);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus(status);
        product.setDeleted(deleted);
        product.setCreatedAt(LocalDateTime.now());

        if (deleted == 1) {
            product.setDeletedAt(LocalDateTime.now());
        }

        productMapper.insert(product);

        return product;
    }

    /**
     * 构造一条评价及其订单链路，返回评价 ID。
     *
     * @param reviewerId   评价人用户 ID（买家或商家）
     * @param reviewType   BUYER_TO_SELLER / MERCHANT_TO_BUYER
     * @param returnStatus null 表示无退货
     */
    private Long createReview(
            Product product,
            Long reviewerId,
            String reviewType,
            int rating,
            String returnStatus,
            LocalDateTime createdAt) {

        String unique = System.nanoTime() + "_" + SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now();

        Long revieweeId = TYPE_BUYER.equals(reviewType)
                ? merchantUserA.getId()
                : buyerUser.getId();

        // 评价归属商家由订单决定，保证商品与商家一致
        Long merchantId = product.getMerchantId();
        Long merchantUserId = merchantId.equals(merchantA.getId())
                ? merchantUserA.getId()
                : merchantUserB.getId();

        if (TYPE_BUYER.equals(reviewType)) {
            revieweeId = merchantUserId;
        }

        Order order = new Order();
        order.setOrderNo("S9O" + unique);
        order.setUserId(buyerUser.getId());
        order.setTotalAmount(product.getPrice());
        order.setStatus("COMPLETED");
        order.setCreatedAt(now);
        order.setCompletedAt(now);
        orderMapper.insert(order);

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(order.getId());
        merchantOrder.setMerchantId(merchantId);
        merchantOrder.setSubOrderNo("S9M" + unique);
        merchantOrder.setTotalAmount(product.getPrice());
        merchantOrder.setStatus("COMPLETED");
        merchantOrder.setCreatedAt(now);
        merchantOrder.setCompletedAt(now);
        merchantOrderMapper.insert(merchantOrder);

        OrderItem item = new OrderItem();
        item.setMerchantOrderId(merchantOrder.getId());
        item.setProductId(product.getId());
        item.setProductName(product.getName());
        item.setPrice(product.getPrice());
        item.setQuantity(1);
        item.setAmount(product.getPrice());
        item.setCreatedAt(now);
        orderItemMapper.insert(item);

        Review review = new Review();
        review.setOrderItemId(item.getId());
        review.setReviewerId(reviewerId);
        review.setRevieweeId(revieweeId);
        review.setReviewType(reviewType);
        review.setRating(rating);
        review.setContent("S9_REVIEW_" + reviewType);
        review.setCreatedAt(createdAt);
        reviewMapper.insert(review);

        if (returnStatus != null) {

            ReturnRequest returnRequest = new ReturnRequest();
            returnRequest.setOrderItemId(item.getId());
            returnRequest.setUserId(buyerUser.getId());
            returnRequest.setReason("S9 店铺评价退货");
            returnRequest.setStatus(returnStatus);
            returnRequest.setCreatedAt(now);
            returnRequestMapper.insert(returnRequest);
        }

        return review.getId();
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("第九阶段测试用户");
        user.setPhone("13900000000");
        user.setEmail(username + "@test.com");
        user.setRole("USER");
        user.setStatus("ACTIVE");

        userMapper.insert(user);

        return user;
    }

    private Merchant createMerchant(
            Long userId,
            String shopName,
            int level,
            String auditStatus) {

        Merchant merchant = new Merchant();
        merchant.setUserId(userId);
        merchant.setShopName(shopName);
        merchant.setShopDescription("S9 店铺简介");
        merchant.setIdCardImage("https://example.com/s9-id.png");
        merchant.setBusinessLicenseImage("https://example.com/s9-license.png");
        merchant.setRealName("S9 店主");
        merchant.setGender("M");
        merchant.setPhone("13900000001");
        merchant.setBankAccount("6222000011112222");
        merchant.setLevel(level);
        merchant.setFeeRate(new BigDecimal("0.05"));
        merchant.setSatisfactionRate(new BigDecimal("100.00"));
        merchant.setCreatedAt(LocalDateTime.now());
        merchant.setAuditStatus(auditStatus);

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

            List<OrderItem> items = orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getProductId, productIds));

            if (!items.isEmpty()) {

                List<Long> itemIds = new ArrayList<>();
                List<Long> merchantOrderIds = new ArrayList<>();

                for (OrderItem item : items) {
                    itemIds.add(item.getId());
                    merchantOrderIds.add(item.getMerchantOrderId());
                }

                reviewMapper.delete(
                        new LambdaQueryWrapper<Review>()
                                .in(Review::getOrderItemId, itemIds));

                returnRequestMapper.delete(
                        new LambdaQueryWrapper<ReturnRequest>()
                                .in(ReturnRequest::getOrderItemId, itemIds));

                orderItemMapper.deleteBatchIds(itemIds);

                List<Long> orderIds = new ArrayList<>();

                for (MerchantOrder merchantOrder
                        : merchantOrderMapper.selectList(
                        new LambdaQueryWrapper<MerchantOrder>()
                                .in(MerchantOrder::getId, merchantOrderIds))) {
                    orderIds.add(merchantOrder.getOrderId());
                }

                merchantOrderMapper.deleteBatchIds(merchantOrderIds);

                if (!orderIds.isEmpty()) {
                    orderMapper.deleteBatchIds(orderIds);
                }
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
                        .in(User::getUsername, List.of(
                                USER_MERCHANT_A,
                                USER_MERCHANT_B,
                                USER_BUYER,
                                USER_PENDING,
                                USER_REJECTED)));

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
