package com.campus.backend.mapper;

import com.campus.backend.dto.MerchantEvaluationStats;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 商家近 12 个月经营统计。
 *
 * <p>字段依据：
 * <ul>
 *   <li>评价：review.review_type='BUYER_TO_SELLER'，通过 order_item.merchant_order_id
 *       关联商家；有效评价复用 A9 规则——不存在 APPROVED 退货申请。</li>
 *   <li>交易额：按 order_item 明细统计 status='SETTLED' 且 settled_at 落在
 *       统计窗口内的 settlement_record.total_amount；只有该明细存在 APPROVED
 *       退款时才扣除该明细金额，部分退款不会连带扣除同订单其他明细。</li>
 *   <li>完成订单数：按退款后的净成交情况统计——同一 merchant_order 下明细
 *       净金额合计大于 0 才计 1 笔；全部退款计 0 笔，且同一订单最多计 1 笔。
 *       未结算订单与取消订单自然不计入。</li>
 * </ul>
 */
@Mapper
public interface MerchantEvaluationStatsMapper {

    String VALID_REVIEW_CONDITION =
            "NOT EXISTS (SELECT 1 FROM return_request rr "
                    + "WHERE rr.order_item_id = r.order_item_id "
                    + "AND rr.status = 'APPROVED')";

    @Select("SELECT COUNT(*) AS validReviewCount, "
            + "AVG(r.rating) AS averageRating "
            + "FROM review r "
            + "JOIN order_item oi ON oi.id = r.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "WHERE r.review_type = 'BUYER_TO_SELLER' "
            + "AND mo.merchant_id = #{merchantId} "
            + "AND r.created_at >= #{start} AND r.created_at < #{end} "
            + "AND " + VALID_REVIEW_CONDITION)
    MerchantEvaluationStats selectReviewStats(
            @Param("merchantId") Long merchantId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    @Select("SELECT COALESCE(SUM(x.netAmount), 0) AS settledAmount, "
            + "COUNT(DISTINCT CASE WHEN x.netAmount > 0 "
            + "THEN x.merchantOrderId END) AS completedOrderCount "
            + "FROM ("
            + "SELECT oi.merchant_order_id AS merchantOrderId, "
            + "sr.order_item_id AS orderItemId, "
            + "SUM(CASE WHEN rr.id IS NULL THEN sr.total_amount ELSE 0 END) "
            + "AS netAmount "
            + "FROM settlement_record sr "
            + "JOIN order_item oi ON oi.id = sr.order_item_id "
            + "LEFT JOIN return_request rr ON rr.order_item_id = sr.order_item_id "
            + "AND rr.status = 'APPROVED' "
            + "WHERE sr.merchant_id = #{merchantId} "
            + "AND sr.status = 'SETTLED' "
            + "AND sr.settled_at >= #{start} AND sr.settled_at < #{end} "
            + "GROUP BY oi.merchant_order_id, sr.order_item_id"
            + ") x")
    MerchantEvaluationStats selectSettlementStats(
            @Param("merchantId") Long merchantId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);
}
