package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.entity.CartItem;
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
import com.campus.backend.mapper.CartItemMapper;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第八阶段：商品搜索与销量/好评率排序测试。
 *
 * <p>覆盖跨商家搜索、关键词首尾空格、价格/销量/好评率排序、
 * 无评价商品与 A9 退款评价排除、稳定次级排序、分页稳定性、
 * 非法排序参数与可见性规则。</p>
 *
 * <p>只连接 campus_second_hand_test，所有数据使用 S8_SORT_ 前缀并在结束后清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class ProductSearchSortTest {

    private static final String NAME_PREFIX = "S8_SORT_";

    private static final String USER_MERCHANT_A = "s8_sort_merchant_a";
    private static final String USER_MERCHANT_B = "s8_sort_merchant_b";
    private static final String USER_BUYER = "s8_sort_buyer";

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
    private CartItemMapper cartItemMapper;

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

        merchantA = createMerchant(merchantUserA.getId(), "S8 排序店铺A");
        merchantB = createMerchant(merchantUserB.getId(), "S8 排序店铺B");
    }

    @AfterEach
    void tearDown() {
        cleanTestData();
    }

    // ==================== 1. 跨商家名称搜索 ====================

    @Test
    void shouldSearchAcrossMerchants() throws Exception {

        Product a = createProduct("CROSS_A", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, LocalDateTime.now());
        Product b = createProduct("CROSS_B", merchantB.getId(),
                "20.00", 0, "ON_SALE", 0, LocalDateTime.now());

        MvcResult result = search(NAME_PREFIX + "CROSS", "1", "10", null);

        assertEquals(2L, totalOf(result));
        assertTrue(idsOf(result).containsAll(List.of(a.getId(), b.getId())));
    }

    // ==================== 2. 空关键词与首尾空格 ====================

    @Test
    void shouldTrimKeywordAndHandleEmptyKeyword() throws Exception {

        Product product = createProduct("TRIM", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, LocalDateTime.now());

        // 首尾空格应被去除后正常命中
        MvcResult spaced = search("   " + NAME_PREFIX + "TRIM   ",
                "1", "10", null);
        assertEquals(1L, totalOf(spaced));
        assertEquals(product.getId(), idsOf(spaced).get(0));

        // 纯空格关键词按“无关键词”处理，返回在售列表而不报错
        MvcResult blank = search("     ", "1", "10", null);
        assertTrue(totalOf(blank) >= 1);

        // 空字符串关键词同样不报错
        MvcResult empty = search("", "1", "10", null);
        assertTrue(totalOf(empty) >= 1);
    }

    // ==================== 3. 价格升序（含同价 id 降序） ====================

    @Test
    void shouldSortByPriceAscendingWithStableTie() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product p30 = createProduct("PRICE_ASC_30", merchantA.getId(),
                "30.00", 0, "ON_SALE", 0, base);
        Product p10 = createProduct("PRICE_ASC_10", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, base);
        Product p20 = createProduct("PRICE_ASC_20", merchantB.getId(),
                "20.00", 0, "ON_SALE", 0, base);
        Product tieFirst = createProduct("PRICE_ASC_TIE_1", merchantB.getId(),
                "15.00", 0, "ON_SALE", 0, base);
        Product tieSecond = createProduct("PRICE_ASC_TIE_2", merchantA.getId(),
                "15.00", 0, "ON_SALE", 0, base);

        MvcResult result = search(NAME_PREFIX + "PRICE_ASC",
                "1", "20", "price_asc");

        assertEquals(List.of(p10.getId(), tieSecond.getId(),
                        tieFirst.getId(), p20.getId(), p30.getId()),
                idsOf(result));
    }

    // ==================== 4. 价格降序 ====================

    @Test
    void shouldSortByPriceDescendingWithStableTie() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product low = createProduct("PRICE_DESC_LOW", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, base);
        Product high = createProduct("PRICE_DESC_HIGH", merchantB.getId(),
                "30.00", 0, "ON_SALE", 0, base);
        Product tieFirst = createProduct("PRICE_DESC_TIE_1", merchantA.getId(),
                "20.00", 0, "ON_SALE", 0, base);
        Product tieSecond = createProduct("PRICE_DESC_TIE_2", merchantB.getId(),
                "20.00", 0, "ON_SALE", 0, base);

        MvcResult result = search(NAME_PREFIX + "PRICE_DESC",
                "1", "20", "price_desc");

        assertEquals(List.of(high.getId(), tieSecond.getId(),
                        tieFirst.getId(), low.getId()),
                idsOf(result));
    }

    // ==================== 5. 销量降序（含同销量 id 降序） ====================

    @Test
    void shouldSortBySalesDescendingWithStableTie() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product s5 = createProduct("SALES_5", merchantA.getId(),
                "10.00", 5, "ON_SALE", 0, base);
        Product s50old = createProduct("SALES_50_OLD", merchantB.getId(),
                "10.00", 50, "ON_SALE", 0, base);
        Product s50new = createProduct("SALES_50_NEW", merchantA.getId(),
                "10.00", 50, "ON_SALE", 0, base);
        Product s20 = createProduct("SALES_20", merchantB.getId(),
                "10.00", 20, "ON_SALE", 0, base);

        MvcResult result = search(NAME_PREFIX + "SALES_",
                "1", "20", "sales_desc");

        assertEquals(List.of(s50new.getId(), s50old.getId(),
                        s20.getId(), s5.getId()),
                idsOf(result));
    }

    // ==================== 6. 好评率降序 + 无评价商品排在后面 ====================

    @Test
    void shouldSortByRatingDescendingAndPutNoReviewProductsLast()
            throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product rate100LowSales = createProduct("RATING_100_A",
                merchantA.getId(), "10.00", 1, "ON_SALE", 0, base);
        Product rate100HighSales = createProduct("RATING_100_B",
                merchantB.getId(), "10.00", 30, "ON_SALE", 0, base);
        Product rate50 = createProduct("RATING_50", merchantA.getId(),
                "10.00", 20, "ON_SALE", 0, base);
        Product noReview = createProduct("RATING_NONE", merchantB.getId(),
                "10.00", 999, "ON_SALE", 0, base);

        createReview(rate100LowSales, merchantUserA.getId(), 5, null);
        createReview(rate100LowSales, merchantUserA.getId(), 4, null);

        createReview(rate100HighSales, merchantUserB.getId(), 5, null);
        createReview(rate100HighSales, merchantUserB.getId(), 5, null);

        createReview(rate50, merchantUserA.getId(), 5, null);
        createReview(rate50, merchantUserA.getId(), 3, null);

        MvcResult result = search(NAME_PREFIX + "RATING_",
                "1", "20", "rating_desc");

        // 100% 同分按销量降序；50% 次之；无有效评价（0%）最后
        assertEquals(List.of(rate100HighSales.getId(), rate100LowSales.getId(),
                        rate50.getId(), noReview.getId()),
                idsOf(result));
    }

    // ==================== 7. 好评率相同按销量、再按 id 降序 ====================

    @Test
    void shouldOrderRatingTieBySalesThenId() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product tieSalesLow = createProduct("RATING_TIE_A",
                merchantA.getId(), "10.00", 1, "ON_SALE", 0, base);
        Product tieSalesHigh = createProduct("RATING_TIE_B",
                merchantB.getId(), "10.00", 99, "ON_SALE", 0, base);
        Product tieSalesEqualOld = createProduct("RATING_TIE_C",
                merchantA.getId(), "10.00", 50, "ON_SALE", 0, base);
        Product tieSalesEqualNew = createProduct("RATING_TIE_D",
                merchantB.getId(), "10.00", 50, "ON_SALE", 0, base);

        for (Product product : List.of(tieSalesLow, tieSalesHigh,
                tieSalesEqualOld, tieSalesEqualNew)) {
            createReview(product,
                    merchantA.getId().equals(product.getMerchantId())
                            ? merchantUserA.getId()
                            : merchantUserB.getId(),
                    5, null);
        }

        MvcResult result = search(NAME_PREFIX + "RATING_TIE",
                "1", "20", "rating_desc");

        // 同为 100%：销量 99 > 50 > 50 > 1；销量相同的两个按 id 降序
        assertEquals(List.of(tieSalesHigh.getId(), tieSalesEqualNew.getId(),
                        tieSalesEqualOld.getId(), tieSalesLow.getId()),
                idsOf(result));
    }

    // ==================== 8. 已通过退货的评价按 A9 规则排除 ====================

    @Test
    void shouldExcludeApprovedReturnReviewsFromRatingSort() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product allRefunded = createProduct("RATING_REFUNDED",
                merchantA.getId(), "10.00", 50, "ON_SALE", 0, base);
        Product withPending = createProduct("RATING_PENDING",
                merchantB.getId(), "10.00", 10, "ON_SALE", 0, base);
        Product validPositive = createProduct("RATING_VALID",
                merchantA.getId(), "10.00", 1, "ON_SALE", 0, base);

        // 已通过退货：5 星评价不计入有效评价
        createReview(allRefunded, merchantUserA.getId(), 5, "APPROVED");
        createReview(allRefunded, merchantUserA.getId(), 5, "APPROVED");

        // 待审核退货（PENDING）：按 A9 规则仍属于有效评价
        createReview(withPending, merchantUserB.getId(), 3, "PENDING");

        // 正常有效好评
        createReview(validPositive, merchantUserA.getId(), 4, null);

        MvcResult result = search(NAME_PREFIX + "RATING_",
                "1", "20", "rating_desc");

        // validPositive 100% > withPending 0% > allRefunded 无有效评价 0%
        // 0% 内部按销量降序：allRefunded(50) 在 withPending(10) 之前
        assertEquals(List.of(validPositive.getId(), allRefunded.getId(),
                        withPending.getId()),
                idsOf(result));

        // 直接核对 A9 统计口径：已通过退货的评价不计入有效评价
        mockMvc.perform(get("/reviews/product/" + allRefunded.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.validReviewCount").value(0))
                .andExpect(jsonPath("$.data.summary.positiveCount").value(0));

        mockMvc.perform(get("/reviews/product/" + withPending.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.validReviewCount").value(1))
                .andExpect(jsonPath("$.data.summary.positiveCount").value(0));
    }

    // ==================== 9. 不同排序方式下分页正确 ====================

    @Test
    void shouldKeepPaginationStableUnderDifferentSorts() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product p1 = createProduct("PAGE_10", merchantA.getId(),
                "10.00", 1, "ON_SALE", 0, base);
        Product p2 = createProduct("PAGE_20", merchantB.getId(),
                "20.00", 5, "ON_SALE", 0, base);
        Product p3 = createProduct("PAGE_30", merchantA.getId(),
                "30.00", 9, "ON_SALE", 0, base);
        Product p4 = createProduct("PAGE_40", merchantB.getId(),
                "40.00", 20, "ON_SALE", 0, base);
        Product p5 = createProduct("PAGE_50", merchantA.getId(),
                "50.00", 30, "ON_SALE", 0, base);

        // 价格升序第一页
        MvcResult pricePage1 = search(NAME_PREFIX + "PAGE_",
                "1", "2", "price_asc");
        assertEquals(List.of(p1.getId(), p2.getId()), idsOf(pricePage1));
        assertEquals(5L, totalOf(pricePage1));

        // 价格升序第二页，与第一页不重复
        MvcResult pricePage2 = search(NAME_PREFIX + "PAGE_",
                "2", "2", "price_asc");
        assertEquals(List.of(p3.getId(), p4.getId()), idsOf(pricePage2));

        // 销量降序第一页
        MvcResult salesPage1 = search(NAME_PREFIX + "PAGE_",
                "1", "2", "sales_desc");
        assertEquals(List.of(p5.getId(), p4.getId()), idsOf(salesPage1));

        // 好评率降序：全部无评价，按销量降序，与销量排序一致
        MvcResult ratingPage1 = search(NAME_PREFIX + "PAGE_",
                "1", "2", "rating_desc");
        assertEquals(List.of(p5.getId(), p4.getId()), idsOf(ratingPage1));
    }

    // ==================== 10. 非法排序参数安全回退 ====================

    @Test
    void shouldFallbackToDefaultForIllegalSort() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product older = createProduct("ILLEGAL_OLD", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, base.minusDays(1));
        Product newer = createProduct("ILLEGAL_NEW", merchantB.getId(),
                "20.00", 0, "ON_SALE", 0, base);

        String[] illegalSorts = {
                "name_desc",
                "price_asc; DROP TABLE product--",
                "RATING_DESC OR 1=1",
                "default",
        };

        for (String illegal : illegalSorts) {

            MvcResult result = search(NAME_PREFIX + "ILLEGAL_",
                    "1", "20", illegal);

            // 非白名单值按默认排序（创建时间倒序），且商品表仍然存在
            assertEquals(List.of(newer.getId(), older.getId()),
                    idsOf(result));
        }
    }

    // ==================== 11. 可见性规则不被搜索结果破坏 ====================

    @Test
    void shouldRespectVisibilityRulesInSearch() throws Exception {

        LocalDateTime base = LocalDateTime.now().minusMinutes(10);

        Product onSale = createProduct("VIS_ON_SALE", merchantA.getId(),
                "10.00", 0, "ON_SALE", 0, base);
        createProduct("VIS_PENDING", merchantA.getId(),
                "10.00", 0, "PENDING", 0, base);
        createProduct("VIS_OFF_SALE", merchantB.getId(),
                "10.00", 0, "OFF_SALE", 0, base);
        createProduct("VIS_DELETED", merchantB.getId(),
                "10.00", 0, "ON_SALE", 1, base);

        MvcResult result = search(NAME_PREFIX + "VIS_", "1", "20", null);

        assertEquals(1L, totalOf(result));
        assertEquals(List.of(onSale.getId()), idsOf(result));

        // 待审核商品不会出现在搜索结果
        MvcResult pending = search(NAME_PREFIX + "VIS_PENDING",
                "1", "20", null);
        assertEquals(0L, totalOf(pending));
    }

    // ==================== 测试辅助 ====================

    private MvcResult search(
            String keyword,
            String page,
            String size,
            String sort) throws Exception {

        var request = get("/products")
                .param("keyword", keyword)
                .param("page", page)
                .param("size", size);

        if (sort != null) {
            request.param("sort", sort);
        }

        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
    }

    private long totalOf(MvcResult result) throws Exception {

        Number total = JsonPath.read(
                result.getResponse().getContentAsString(), "$.data.total");

        return total.longValue();
    }

    private List<Long> idsOf(MvcResult result) throws Exception {

        List<?> ids = JsonPath.read(
                result.getResponse().getContentAsString(),
                "$.data.records[*].product.id");

        List<Long> resultIds = new ArrayList<>();

        for (Object id : ids) {
            resultIds.add(((Number) id).longValue());
        }

        return resultIds;
    }

    private Product createProduct(
            String suffix,
            Long merchantId,
            String price,
            int sales,
            String status,
            int deleted,
            LocalDateTime createdAt) {

        Product product = new Product();
        product.setMerchantId(merchantId);
        product.setName(NAME_PREFIX + suffix);
        product.setDescription("第八阶段搜索排序测试商品");
        product.setPrice(new BigDecimal(price));
        product.setStock(100);
        product.setSales(sales);
        product.setConditionLevel("九成新");
        product.setNegotiable(0);
        product.setStatus(status);
        product.setDeleted(deleted);
        product.setCreatedAt(createdAt);

        if (deleted == 1) {
            product.setDeletedAt(LocalDateTime.now());
        }

        productMapper.insert(product);

        return product;
    }

    /**
     * 构造一条商品评价，可选关联退货申请。
     *
     * @param returnStatus null 表示无退货，否则为 PENDING / APPROVED 等状态
     */
    private void createReview(
            Product product,
            Long merchantUserId,
            int rating,
            String returnStatus) {

        String unique = System.nanoTime() + "_" + SEQ.incrementAndGet();
        LocalDateTime now = LocalDateTime.now();

        Order order = new Order();
        order.setOrderNo("S8O" + unique);
        order.setUserId(buyerUser.getId());
        order.setTotalAmount(product.getPrice());
        order.setStatus("COMPLETED");
        order.setCreatedAt(now);
        order.setCompletedAt(now);
        orderMapper.insert(order);

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setOrderId(order.getId());
        merchantOrder.setMerchantId(product.getMerchantId());
        merchantOrder.setSubOrderNo("S8M" + unique);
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
        review.setReviewerId(buyerUser.getId());
        review.setRevieweeId(merchantUserId);
        review.setReviewType("BUYER_TO_SELLER");
        review.setRating(rating);
        review.setContent("S8 排序测试评价");
        review.setCreatedAt(now);
        reviewMapper.insert(review);

        if (returnStatus != null) {

            ReturnRequest returnRequest = new ReturnRequest();
            returnRequest.setOrderItemId(item.getId());
            returnRequest.setUserId(buyerUser.getId());
            returnRequest.setReason("S8 排序测试退货");
            returnRequest.setStatus(returnStatus);
            returnRequest.setCreatedAt(now);
            returnRequestMapper.insert(returnRequest);
        }
    }

    private User createUser(String username) {

        User user = new User();
        user.setUsername(username);
        user.setPassword(ENCODER.encode("Test123456"));
        user.setRealName("第八阶段测试用户");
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
        merchant.setShopDescription("第八阶段搜索排序测试店铺");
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

            cartItemMapper.delete(
                    new LambdaQueryWrapper<CartItem>()
                            .in(CartItem::getProductId, productIds));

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
                                USER_BUYER)));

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
