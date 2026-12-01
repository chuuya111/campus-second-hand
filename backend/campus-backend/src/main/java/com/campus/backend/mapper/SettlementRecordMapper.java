
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.PlatformFeeRecordResponse;
import com.campus.backend.entity.SettlementRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SettlementRecordMapper extends BaseMapper<SettlementRecord> {

    /**
     * 累计已结算手续费收入（仅统计 SETTLED 结算快照）。
     */
    @Select("SELECT COALESCE(SUM(fee_amount), 0) FROM settlement_record "
            + "WHERE status = 'SETTLED'")
    BigDecimal sumSettledFeeIncome();

    /**
     * 指定时间之后已结算的手续费收入，用于本月/今日统计。
     */
    @Select("SELECT COALESCE(SUM(fee_amount), 0) FROM settlement_record "
            + "WHERE status = 'SETTLED' AND settled_at >= #{from}")
    BigDecimal sumSettledFeeIncomeSince(@Param("from") LocalDateTime from);

    /**
     * 平台手续费明细分页，订单号与子订单号来自关联业务表，费率与金额为结算快照。
     */
    @Select("SELECT sr.id AS settlementRecordId, o.id AS orderId, "
            + "o.order_no AS orderNo, mo.sub_order_no AS subOrderNo, "
            + "sr.merchant_id AS merchantId, m.shop_name AS shopName, "
            + "sr.total_amount AS totalAmount, sr.fee_rate AS feeRate, "
            + "sr.fee_amount AS feeAmount, sr.seller_amount AS sellerAmount, "
            + "sr.settled_at AS settledAt "
            + "FROM settlement_record sr "
            + "JOIN order_item oi ON oi.id = sr.order_item_id "
            + "JOIN merchant_order mo ON mo.id = oi.merchant_order_id "
            + "JOIN orders o ON o.id = mo.order_id "
            + "LEFT JOIN merchant m ON m.id = sr.merchant_id "
            + "WHERE sr.status = 'SETTLED' "
            + "ORDER BY sr.settled_at DESC, sr.id DESC "
            + "LIMIT #{offset}, #{size}")
    List<PlatformFeeRecordResponse> selectFeeRecords(
            @Param("offset") long offset,
            @Param("size") int size);

    /**
     * 平台手续费明细总数。
     */
    @Select("SELECT COUNT(*) FROM settlement_record WHERE status = 'SETTLED'")
    long countFeeRecords();

    /**
     * 统计某商家子订单下已生成的结算记录数，用于重复结算幂等判断。
     */
    @Select("SELECT COUNT(*) FROM settlement_record sr "
            + "JOIN order_item oi ON sr.order_item_id = oi.id "
            + "WHERE oi.merchant_order_id = #{merchantOrderId}")
    int countByMerchantOrderId(@Param("merchantOrderId") Long merchantOrderId);
}
