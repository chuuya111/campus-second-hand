package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.MerchantReviewTask;
import com.campus.backend.dto.ReviewStatRow;
import com.campus.backend.dto.ReviewView;
import com.campus.backend.entity.Review;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 评价查询与统计。
 *
 * <p>所有列表均在 SQL 层分页；统计中的“有效评价”统一指
 * 对应订单明细不存在已通过（APPROVED）退货申请的评价。</p>
 */
@Mapper
public interface ReviewMapper extends BaseMapper<Review> {

    String VALID_CONDITION =
            "NOT EXISTS (SELECT 1 FROM return_request rr "
                    + "WHERE rr.order_item_id = r.order_item_id "
                    + "AND rr.status = 'APPROVED')";

    String BASE_SELECT =
            "SELECT r.id AS id, "
                    + "r.order_item_id AS orderItemId, "
                    + "oi.product_id AS productId, "
                    + "oi.product_name AS productName, "
                    + "mo.id AS merchantOrderId, "
                    + "mo.merchant_id AS merchantId, "
                    + "m.shop_name AS shopName, "
                    + "r.reviewer_id AS reviewerId, "
                    + "ru.username AS reviewerName, "
                    + "r.reviewee_id AS revieweeId, "
                    + "eu.username AS revieweeName, "
                    + "r.review_type AS reviewType, "
                    + "r.rating AS rating, "
                    + "r.content AS content, "
                    + "r.created_at AS createdAt, "
                    + "CASE WHEN " + VALID_CONDITION
                    + " THEN 1 ELSE 0 END AS valid "
                    + "FROM review r "
                    + "JOIN order_item oi ON oi.id = r.order_item_id "
                    + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
                    + "JOIN merchant m ON m.id = mo.merchant_id "
                    + "JOIN sys_user ru ON ru.id = r.reviewer_id "
                    + "JOIN sys_user eu ON eu.id = r.reviewee_id ";

    String ADMIN_WHERE =
            "<where>"
                    + "<if test='reviewType != null'> AND r.review_type = #{reviewType}</if>"
                    + "<if test='merchantId != null'> AND mo.merchant_id = #{merchantId}</if>"
                    + "<if test='userId != null'> AND (r.reviewer_id = #{userId} OR r.reviewee_id = #{userId})</if>"
                    + "<if test='valid != null and valid'> AND " + VALID_CONDITION + "</if>"
                    + "<if test='valid != null and !valid'> AND NOT (" + VALID_CONDITION + ")</if>"
                    + "</where>";

    // ==================== 商品评价 ====================

    @Select(BASE_SELECT
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND oi.product_id = #{productId} "
            + "ORDER BY r.created_at DESC, r.id DESC LIMIT #{offset}, #{size}")
    List<ReviewView> selectProductReviews(
            @Param("productId") Long productId,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("SELECT COUNT(*) FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND oi.product_id = #{productId}")
    long countProductReviews(@Param("productId") Long productId);

    // ==================== 商家评价 ====================

    @Select(BASE_SELECT
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND mo.merchant_id = #{merchantId} "
            + "ORDER BY r.created_at DESC, r.id DESC LIMIT #{offset}, #{size}")
    List<ReviewView> selectMerchantReviews(
            @Param("merchantId") Long merchantId,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("SELECT COUNT(*) FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND mo.merchant_id = #{merchantId}")
    long countMerchantReviews(@Param("merchantId") Long merchantId);

    // ==================== 我收到的评价 ====================

    @Select("<script>" + BASE_SELECT
            + "WHERE r.reviewee_id = #{userId}"
            + "<if test='reviewType != null'> AND r.review_type = #{reviewType}</if> "
            + "ORDER BY r.created_at DESC, r.id DESC LIMIT #{offset}, #{size}</script>")
    List<ReviewView> selectReceivedReviews(
            @Param("userId") Long userId,
            @Param("reviewType") String reviewType,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("<script>SELECT COUNT(*) FROM review r "
            + "WHERE r.reviewee_id = #{userId}"
            + "<if test='reviewType != null'> AND r.review_type = #{reviewType}</if></script>")
    long countReceivedReviews(
            @Param("userId") Long userId,
            @Param("reviewType") String reviewType);

    // ==================== 订单评价（参与方） ====================

    @Select(BASE_SELECT
            + "WHERE mo.order_id = #{orderId} "
            + "ORDER BY r.created_at DESC, r.id DESC LIMIT #{offset}, #{size}")
    List<ReviewView> selectOrderReviews(
            @Param("orderId") Long orderId,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("SELECT COUNT(*) FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "WHERE mo.order_id = #{orderId}")
    long countOrderReviews(@Param("orderId") Long orderId);

    // ==================== 管理员查询 ====================

    @Select("<script>" + BASE_SELECT + ADMIN_WHERE
            + " ORDER BY r.created_at DESC, r.id DESC LIMIT #{offset}, #{size}</script>")
    List<ReviewView> selectAdminReviews(
            @Param("reviewType") String reviewType,
            @Param("merchantId") Long merchantId,
            @Param("userId") Long userId,
            @Param("valid") Boolean valid,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("<script>SELECT COUNT(*) FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + ADMIN_WHERE + "</script>")
    long countAdminReviews(
            @Param("reviewType") String reviewType,
            @Param("merchantId") Long merchantId,
            @Param("userId") Long userId,
            @Param("valid") Boolean valid);

    // ==================== 商家待评价买家任务 ====================

    @Select("SELECT oi.id AS orderItemId, "
            + "o.id AS orderId, "
            + "o.order_no AS orderNo, "
            + "mo.id AS merchantOrderId, "
            + "mo.sub_order_no AS subOrderNo, "
            + "oi.product_id AS productId, "
            + "oi.product_name AS productName, "
            + "o.user_id AS buyerId, "
            + "u.username AS buyerName, "
            + "mo.completed_at AS completedAt, "
            + "CASE WHEN r.id IS NULL THEN 0 ELSE 1 END AS reviewed, "
            + "r.id AS reviewId, "
            + "r.rating AS rating, "
            + "r.content AS content "
            + "FROM order_item oi "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "JOIN orders o ON o.id = mo.order_id "
            + "JOIN sys_user u ON u.id = o.user_id "
            + "LEFT JOIN review r ON r.order_item_id = oi.id "
            + "AND r.review_type = 'MERCHANT_TO_BUYER' "
            + "WHERE mo.merchant_id = #{merchantId} "
            + "AND mo.status = 'COMPLETED' "
            + "AND mo.completed_at IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM return_request rr "
            + "WHERE rr.order_item_id = oi.id "
            + "AND rr.status IN ('PENDING', 'APPROVED')) "
            + "ORDER BY mo.completed_at DESC, oi.id DESC "
            + "LIMIT #{offset}, #{size}")
    List<MerchantReviewTask> selectMerchantReviewTasks(
            @Param("merchantId") Long merchantId,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("SELECT COUNT(*) FROM order_item oi "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "WHERE mo.merchant_id = #{merchantId} "
            + "AND mo.status = 'COMPLETED' "
            + "AND mo.completed_at IS NOT NULL "
            + "AND NOT EXISTS (SELECT 1 FROM return_request rr "
            + "WHERE rr.order_item_id = oi.id "
            + "AND rr.status IN ('PENDING', 'APPROVED'))")
    long countMerchantReviewTasks(@Param("merchantId") Long merchantId);

    // ==================== 统计 ====================

    @Select("SELECT COUNT(*) AS totalCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " THEN 1 ELSE 0 END), 0) AS validCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " AND r.rating >= 4 THEN 1 ELSE 0 END), 0) AS positiveCount, "
            + "AVG(CASE WHEN " + VALID_CONDITION
            + " THEN r.rating END) AS averageRating "
            + "FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND mo.merchant_id = #{merchantId}")
    ReviewStatRow selectMerchantStats(@Param("merchantId") Long merchantId);

    @Select("SELECT COUNT(*) AS totalCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " THEN 1 ELSE 0 END), 0) AS validCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " AND r.rating >= 4 THEN 1 ELSE 0 END), 0) AS positiveCount, "
            + "AVG(CASE WHEN " + VALID_CONDITION
            + " THEN r.rating END) AS averageRating "
            + "FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "WHERE r.review_type = 'BUYER_TO_SELLER' AND oi.product_id = #{productId}")
    ReviewStatRow selectProductStats(@Param("productId") Long productId);

    @Select("<script>SELECT COUNT(*) AS totalCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " THEN 1 ELSE 0 END), 0) AS validCount, "
            + "COALESCE(SUM(CASE WHEN " + VALID_CONDITION
            + " AND r.rating >= 4 THEN 1 ELSE 0 END), 0) AS positiveCount, "
            + "AVG(CASE WHEN " + VALID_CONDITION
            + " THEN r.rating END) AS averageRating "
            + "FROM review r WHERE r.reviewee_id = #{userId}"
            + "<if test='reviewType != null'> AND r.review_type = #{reviewType}</if>"
            + "</script>")
    ReviewStatRow selectReceivedStats(
            @Param("userId") Long userId,
            @Param("reviewType") String reviewType);
}
