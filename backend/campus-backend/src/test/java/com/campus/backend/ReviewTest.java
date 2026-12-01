package com.campus.backend;

import com.campus.backend.dto.ReviewCreateRequest;
import com.campus.backend.dto.ReviewPageResponse;
import com.campus.backend.dto.ReviewSummary;
import com.campus.backend.dto.ReviewView;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.service.ReviewService;
import com.campus.backend.support.TestDatabaseGuard;
import com.campus.backend.support.TestDatabaseGuardConfig;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A9 买卖双方评价系统测试。
 *
 * <p>只连接 campus_second_hand_test；资金与订单数据均为测试专用，
 * 使用 A9_ 前缀并在结束后按外键顺序清理。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class ReviewTest {

    private static final String PREFIX = "A9_";
    private static final String AUTH_PREFIX = "Bearer ";
    private static final BigDecimal AMOUNT = new BigDecimal("100.00");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ReviewService reviewService;

    @Autowired
    private JwtUtil jwtUtil;

    private long sequence;

    private long buyerId;
    private long outsiderId;
    private long sellerAUserId;
    private long sellerBUserId;
    private long merchantAId;
    private long merchantBId;
    private long productAId;
    private long productBId;

    private String buyerToken;
    private String outsiderToken;
    private String sellerAToken;
    private String sellerBToken;

    private final List<Long> testUserIds = new ArrayList<>();
    private final List<Long> merchantIds = new ArrayList<>();
    private final List<Long> productIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> merchantOrderIds = new ArrayList<>();
    private final List<Long> orderItemIds = new ArrayList<>();

    @BeforeEach
    void setUp() {

        TestDatabaseGuard.verify(dataSource);
        assertEquals("campus_second_hand_test", jdbc.queryForObject(
                "SELECT DATABASE()", String.class));

        buyerId = createUser("buyer", "USER");
        outsiderId = createUser("outsider", "USER");
        sellerAUserId = createUser("sellerA", "USER");
        sellerBUserId = createUser("sellerB", "USER");

        merchantAId = createMerchant(sellerAUserId, "A店");
        merchantBId = createMerchant(sellerBUserId, "B店");

        productAId = createProduct(merchantAId, "商品A");
        productBId = createProduct(merchantBId, "商品B");

        buyerToken = AUTH_PREFIX + jwtUtil.generateToken(
                buyerId, PREFIX + "buyer");
        outsiderToken = AUTH_PREFIX + jwtUtil.generateToken(
                outsiderId, PREFIX + "outsider");
        sellerAToken = AUTH_PREFIX + jwtUtil.generateToken(
                sellerAUserId, PREFIX + "sellerA");
        sellerBToken = AUTH_PREFIX + jwtUtil.generateToken(
                sellerBUserId, PREFIX + "sellerB");
    }

    @AfterEach
    void tearDown() {

        for (Long orderItemId : orderItemIds) {
            jdbc.update("DELETE FROM review WHERE order_item_id = ?", orderItemId);
            jdbc.update("DELETE FROM return_request WHERE order_item_id = ?",
                    orderItemId);
        }

        for (Long userId : testUserIds) {
            jdbc.update(
                    "DELETE FROM review WHERE reviewer_id = ? OR reviewee_id = ?",
                    userId, userId);
            jdbc.update("DELETE FROM return_request WHERE user_id = ?", userId);
        }

        for (Long merchantOrderId : merchantOrderIds) {
            jdbc.update("DELETE FROM order_item WHERE merchant_order_id = ?",
                    merchantOrderId);
            jdbc.update("DELETE FROM merchant_order WHERE id = ?",
                    merchantOrderId);
        }

        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM orders WHERE id = ?", orderId);
        }

        for (Long productId : productIds) {
            jdbc.update("DELETE FROM product WHERE id = ?", productId);
        }

        for (Long merchantId : merchantIds) {
            jdbc.update("DELETE FROM merchant WHERE id = ?", merchantId);
        }

        for (Long userId : testUserIds) {
            jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
        }
    }

    // ==================== 1. 买家正常评价 ====================

    @Test
    void shouldCreateBuyerReviewForCompletedOrder() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);
        completeMerchantOrder(orderId, merchantOrderId);

        ReviewCreateRequest request = reviewRequest(itemId, 5, "商品很好，商家发货快");

        ReviewView view = reviewService.createBuyerReview(buyerToken, request);

        assertEquals(buyerId, view.getReviewerId());
        assertEquals(sellerAUserId, view.getRevieweeId(), "买家评价的被评价人应为商家用户");
        assertEquals(ReviewService.TYPE_BUYER_TO_SELLER, view.getReviewType());
        assertEquals(5, view.getRating());
        assertEquals("商品很好，商家发货快", view.getContent());
        assertEquals(merchantAId, view.getMerchantId());
        assertEquals(1, reviewCount(itemId));
    }

    // ==================== 2. 商家正常评价买家 ====================

    @Test
    void shouldCreateMerchantReviewForCompletedOrder() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);
        completeMerchantOrder(orderId, merchantOrderId);

        ReviewView view = reviewService.createMerchantReview(
                sellerAToken, reviewRequest(itemId, 4, "买家沟通顺畅"));

        assertEquals(sellerAUserId, view.getReviewerId());
        assertEquals(buyerId, view.getRevieweeId(), "商家评价的被评价人应为买家");
        assertEquals(ReviewService.TYPE_MERCHANT_TO_BUYER, view.getReviewType());
        assertEquals(4, view.getRating());
        assertEquals(1, reviewCount(itemId));
    }

    // ==================== 3. 非订单买家不能评价 ====================

    @Test
    void shouldRejectReviewByNonOrderBuyer() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);
        completeMerchantOrder(orderId, merchantOrderId);

        ForbiddenException error = assertThrows(
                ForbiddenException.class,
                () -> reviewService.createBuyerReview(
                        outsiderToken, reviewRequest(itemId, 5, "冒充评价"))
        );

        assertTrue(error.getMessage().contains("无权评价"));
        assertEquals(0, reviewCount(itemId));
    }

    // ==================== 4. 非订单商家不能评价 ====================

    @Test
    void shouldRejectReviewByNonOrderMerchant() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);
        completeMerchantOrder(orderId, merchantOrderId);

        ForbiddenException error = assertThrows(
                ForbiddenException.class,
                () -> reviewService.createMerchantReview(
                        sellerBToken, reviewRequest(itemId, 5, "越权评价"))
        );

        assertTrue(error.getMessage().contains("无权评价其他商家"));
        assertEquals(0, reviewCount(itemId));
    }

    // ==================== 5. 未完成订单不能评价 ====================

    @Test
    void shouldRejectReviewBeforeCompleted() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);

        BusinessException buyerError = assertThrows(
                BusinessException.class,
                () -> reviewService.createBuyerReview(
                        buyerToken, reviewRequest(itemId, 5, "提前评价"))
        );
        assertTrue(buyerError.getMessage().contains("尚未完成收货"));

        BusinessException merchantError = assertThrows(
                BusinessException.class,
                () -> reviewService.createMerchantReview(
                        sellerAToken, reviewRequest(itemId, 5, "提前评价"))
        );
        assertTrue(merchantError.getMessage().contains("尚未完成收货"));

        assertEquals(0, reviewCount(itemId));
    }

    // ==================== 6. 重复评价被拒绝 ====================

    @Test
    void shouldRejectDuplicateReview() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);
        completeMerchantOrder(orderId, merchantOrderId);

        reviewService.createBuyerReview(
                buyerToken, reviewRequest(itemId, 5, "第一次评价"));

        BusinessException error = assertThrows(
                BusinessException.class,
                () -> reviewService.createBuyerReview(
                        buyerToken, reviewRequest(itemId, 1, "重复评价"))
        );

        assertTrue(error.getMessage().contains("已评价"));
        assertEquals(1, reviewCount(itemId));
    }

    // ==================== 7. 退货规则 ====================

    @Test
    void shouldApplyReturnRules() {

        // 7.1 退货待审核：不可评价
        long pendingOrderId = createOrder(buyerId, "PAID");
        long pendingMoId = createMerchantOrder(pendingOrderId, merchantAId);
        long pendingItemId = createOrderItem(pendingMoId, productAId);
        completeMerchantOrder(pendingOrderId, pendingMoId);
        createReturn(pendingItemId, "PENDING");

        BusinessException pendingError = assertThrows(
                BusinessException.class,
                () -> reviewService.createBuyerReview(
                        buyerToken, reviewRequest(pendingItemId, 5, "退货中"))
        );
        assertTrue(pendingError.getMessage().contains("退货审核中"));

        // 7.2 已退款：不可评价
        long approvedOrderId = createOrder(buyerId, "PAID");
        long approvedMoId = createMerchantOrder(approvedOrderId, merchantAId);
        long approvedItemId = createOrderItem(approvedMoId, productAId);
        completeMerchantOrder(approvedOrderId, approvedMoId);
        createReturn(approvedItemId, "APPROVED");

        BusinessException approvedError = assertThrows(
                BusinessException.class,
                () -> reviewService.createBuyerReview(
                        buyerToken, reviewRequest(approvedItemId, 5, "已退款"))
        );
        assertTrue(approvedError.getMessage().contains("已退款"));

        // 7.3 子订单已退款：不可评价
        long refundedOrderId = createOrder(buyerId, "PAID");
        long refundedMoId = createMerchantOrder(refundedOrderId, merchantAId);
        long refundedItemId = createOrderItem(refundedMoId, productAId);
        jdbc.update("UPDATE merchant_order SET status = 'REFUNDED' WHERE id = ?",
                refundedMoId);

        BusinessException refundedError = assertThrows(
                BusinessException.class,
                () -> reviewService.createBuyerReview(
                        buyerToken, reviewRequest(refundedItemId, 5, "已退款"))
        );
        assertTrue(refundedError.getMessage().contains("已退款"));

        // 7.4 退货被拒绝：可以评价
        long rejectedOrderId = createOrder(buyerId, "PAID");
        long rejectedMoId = createMerchantOrder(rejectedOrderId, merchantAId);
        long rejectedItemId = createOrderItem(rejectedMoId, productAId);
        completeMerchantOrder(rejectedOrderId, rejectedMoId);
        createReturn(rejectedItemId, "REJECTED");

        ReviewView view = reviewService.createBuyerReview(
                buyerToken, reviewRequest(rejectedItemId, 4, "退货被拒后评价"));
        assertNotNull(view.getId());
        assertEquals(1, reviewCount(rejectedItemId));

        // 7.5 已完成且未退款：可以评价（由用例 1 覆盖，这里再校验商家侧）
        long normalOrderId = createOrder(buyerId, "PAID");
        long normalMoId = createMerchantOrder(normalOrderId, merchantAId);
        long normalItemId = createOrderItem(normalMoId, productAId);
        completeMerchantOrder(normalOrderId, normalMoId);

        assertNotNull(reviewService.createMerchantReview(
                sellerAToken, reviewRequest(normalItemId, 5, "正常交易")).getId());
    }

    // ==================== 8. 自动确认收货后的评价规则 ====================

    @Test
    void shouldAllowReviewAfterAutoConfirmState() {

        long orderId = createOrder(buyerId, "PAID");
        long merchantOrderId = createMerchantOrder(orderId, merchantAId);
        long itemId = createOrderItem(merchantOrderId, productAId);

        // A7 自动确认写入的状态：子订单 COMPLETED + completed_at
        completeMerchantOrder(orderId, merchantOrderId);

        assertNotNull(jdbc.queryForObject(
                "SELECT completed_at FROM merchant_order WHERE id = ?",
                LocalDateTime.class, merchantOrderId));

        ReviewView buyerView = reviewService.createBuyerReview(
                buyerToken, reviewRequest(itemId, 5, "自动确认后评价商家"));
        ReviewView merchantView = reviewService.createMerchantReview(
                sellerAToken, reviewRequest(itemId, 4, "自动确认后评价买家"));

        assertEquals(ReviewService.TYPE_BUYER_TO_SELLER, buyerView.getReviewType());
        assertEquals(ReviewService.TYPE_MERCHANT_TO_BUYER,
                merchantView.getReviewType());
        assertEquals(2, reviewCount(itemId));
    }

    // ==================== 9. 评价分页 ====================

    @Test
    void shouldPaginateProductReviews() {

        long orderId = createOrder(buyerId, "PAID");

        for (int index = 0; index < 3; index++) {
            long merchantOrderId = createMerchantOrder(orderId, merchantAId);
            long itemId = createOrderItem(merchantOrderId, productAId);
            completeMerchantOrder(orderId, merchantOrderId);
            reviewService.createBuyerReview(
                    buyerToken, reviewRequest(itemId, 5 - index, "第" + index + "条评价"));
        }

        ReviewPageResponse firstPage = reviewService.getProductReviews(
                productAId, 1, 2);

        assertEquals(2, firstPage.getList().size());
        assertEquals(3, firstPage.getTotal());
        assertEquals(2, firstPage.getTotalPages());
        assertEquals(1, firstPage.getPage());
        assertEquals(2, firstPage.getSize());

        ReviewPageResponse secondPage = reviewService.getProductReviews(
                productAId, 2, 2);

        assertEquals(1, secondPage.getList().size());
        assertEquals(3, secondPage.getTotal());
        assertEquals(2, secondPage.getTotalPages());

        ReviewPageResponse merchantPage = reviewService.getMerchantReviews(
                merchantAId, 1, 10);
        assertEquals(3, merchantPage.getList().size());
        assertEquals(merchantAId, merchantPage.getMerchantId());
    }

    // ==================== 10. 满意度与买家好评率 ====================

    @Test
    void shouldCalculateSatisfactionAndBuyerPositiveRate() {

        long orderId = createOrder(buyerId, "PAID");
        int[] ratings = {5, 4, 3, 2};
        List<Long> itemIds = new ArrayList<>();

        for (int rating : ratings) {
            long merchantOrderId = createMerchantOrder(orderId, merchantAId);
            long itemId = createOrderItem(merchantOrderId, productAId);
            completeMerchantOrder(orderId, merchantOrderId);
            reviewService.createBuyerReview(
                    buyerToken, reviewRequest(itemId, rating, "评分 " + rating));
            itemIds.add(itemId);
        }

        ReviewSummary merchantSummary = reviewService.getMerchantSummary(merchantAId);

        assertEquals(4, merchantSummary.getReviewCount());
        assertEquals(4, merchantSummary.getValidReviewCount());
        assertEquals(2, merchantSummary.getPositiveCount());
        assertEquals(0, new BigDecimal("3.50")
                .compareTo(merchantSummary.getAverageRating()));
        assertEquals(0, new BigDecimal("50.00")
                .compareTo(merchantSummary.getPositiveRate()));
        assertEquals(0, new BigDecimal("70.00")
                .compareTo(merchantSummary.getSatisfactionRate()),
                "满意度 = 平均星级 3.50 ÷ 5 × 100% = 70.00");

        // 商家评价买家：5 星、3 星，买家好评率 1/2 = 50.00%
        reviewService.createMerchantReview(
                sellerAToken, reviewRequest(itemIds.get(0), 5, "好买家"));
        reviewService.createMerchantReview(
                sellerAToken, reviewRequest(itemIds.get(1), 3, "一般买家"));

        ReviewSummary buyerSummary = reviewService.getReceivedReviews(
                buyerToken, ReviewService.TYPE_MERCHANT_TO_BUYER, 1, 10)
                .getSummary();

        assertEquals(2, buyerSummary.getReviewCount());
        assertEquals(2, buyerSummary.getValidReviewCount());
        assertEquals(1, buyerSummary.getPositiveCount());
        assertEquals(0, new BigDecimal("50.00")
                .compareTo(buyerSummary.getPositiveRate()));
        assertEquals(0, new BigDecimal("80.00")
                .compareTo(buyerSummary.getSatisfactionRate()));

        // 已评价后订单退款：记录保留，但统计有效评价排除
        createReturn(itemIds.get(3), "APPROVED");

        ReviewSummary updated = reviewService.getMerchantSummary(merchantAId);

        assertEquals(4, updated.getReviewCount(), "评价数量保留全部记录");
        assertEquals(3, updated.getValidReviewCount(), "已退款评价不计入有效评价");
        assertEquals(2, updated.getPositiveCount());
        assertEquals(0, new BigDecimal("4.00")
                .compareTo(updated.getAverageRating()));
        assertEquals(0, new BigDecimal("66.67")
                .compareTo(updated.getPositiveRate()));
        assertEquals(0, new BigDecimal("80.00")
                .compareTo(updated.getSatisfactionRate()),
                "满意度 = 有效评价平均星级 4.00 ÷ 5 × 100% = 80.00");
    }

    // ==================== 测试辅助 ====================

    private ReviewCreateRequest reviewRequest(
            long orderItemId, int rating, String content) {

        ReviewCreateRequest request = new ReviewCreateRequest();
        request.setOrderItemId(orderItemId);
        request.setRating(rating);
        request.setContent(content);

        return request;
    }

    private long createUser(String suffix, String role) {

        String username = PREFIX + suffix + "_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO sys_user(username, password, real_name, role, "
                        + "status, created_at, updated_at) "
                        + "VALUES (?, 'x', ?, ?, 'ACTIVE', NOW(), NOW())",
                username, username, role
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM sys_user WHERE username = ?",
                Long.class, username
        );

        testUserIds.add(id);
        return id;
    }

    private long createMerchant(long userId, String shopName) {

        jdbc.update(
                "INSERT INTO merchant(user_id, shop_name, level, fee_rate, "
                        + "audit_status, created_at) "
                        + "VALUES (?, ?, 1, 0.0010, 'APPROVED', NOW())",
                userId, PREFIX + shopName
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM merchant WHERE user_id = ?",
                Long.class, userId
        );

        merchantIds.add(id);
        return id;
    }

    private long createProduct(long merchantId, String name) {

        jdbc.update(
                "INSERT INTO product(merchant_id, name, price, stock, status, "
                        + "created_at, updated_at, deleted) "
                        + "VALUES (?, ?, ?, 10, 'ON_SALE', NOW(), NOW(), 0)",
                merchantId, PREFIX + name, AMOUNT
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM product WHERE merchant_id = ? AND name = ?",
                Long.class, merchantId, PREFIX + name
        );

        productIds.add(id);
        return id;
    }

    private long createOrder(long userId, String status) {

        String orderNo = PREFIX + "ORDER_" + (++sequence)
                + "_" + System.nanoTime();
        LocalDateTime now = LocalDateTime.now().minusDays(1);

        jdbc.update(
                "INSERT INTO orders(order_no, user_id, total_amount, status, "
                        + "created_at, paid_at) VALUES (?, ?, ?, ?, ?, ?)",
                orderNo, userId, AMOUNT, status, now, now
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM orders WHERE order_no = ?",
                Long.class, orderNo
        );

        orderIds.add(id);
        return id;
    }

    private long createMerchantOrder(long orderId, long merchantId) {

        String subOrderNo = PREFIX + "SUB_" + (++sequence)
                + "_" + System.nanoTime();

        jdbc.update(
                "INSERT INTO merchant_order(order_id, merchant_id, "
                        + "sub_order_no, total_amount, status, created_at) "
                        + "VALUES (?, ?, ?, ?, 'PAID', NOW())",
                orderId, merchantId, subOrderNo, AMOUNT
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM merchant_order WHERE sub_order_no = ?",
                Long.class, subOrderNo
        );

        merchantOrderIds.add(id);
        return id;
    }

    private long createOrderItem(long merchantOrderId, long productId) {

        jdbc.update(
                "INSERT INTO order_item(merchant_order_id, product_id, "
                        + "product_name, price, quantity, amount, created_at) "
                        + "VALUES (?, ?, ?, ?, 1, ?, NOW())",
                merchantOrderId, productId, PREFIX + "商品", AMOUNT, AMOUNT
        );

        long id = jdbc.queryForObject(
                "SELECT id FROM order_item WHERE merchant_order_id = ? "
                        + "ORDER BY id DESC LIMIT 1",
                Long.class, merchantOrderId
        );

        orderItemIds.add(id);
        return id;
    }

    private void completeMerchantOrder(long orderId, long merchantOrderId) {

        LocalDateTime completedAt = LocalDateTime.now();

        jdbc.update(
                "UPDATE merchant_order SET status = 'COMPLETED', "
                        + "completed_at = ? WHERE id = ?",
                completedAt, merchantOrderId
        );
        jdbc.update(
                "UPDATE orders SET status = 'COMPLETED', completed_at = ? "
                        + "WHERE id = ?",
                completedAt, orderId
        );
    }

    private void createReturn(long orderItemId, String status) {

        jdbc.update(
                "INSERT INTO return_request(order_item_id, user_id, reason, "
                        + "status, created_at) VALUES (?, ?, ?, ?, NOW())",
                orderItemId, buyerId, PREFIX + "退货原因", status
        );
    }

    private int reviewCount(long orderItemId) {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM review WHERE order_item_id = ?",
                Integer.class, orderItemId);
    }
}
