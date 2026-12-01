package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.PointsSubsidyRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface PointsSubsidyRecordMapper extends BaseMapper<PointsSubsidyRecord> {

    @Select("SELECT * FROM points_subsidy_record WHERE order_item_id = #{orderItemId}")
    PointsSubsidyRecord selectByOrderItemId(@Param("orderItemId") Long orderItemId);

    @Select("SELECT * FROM points_subsidy_record WHERE order_item_id = #{orderItemId} FOR UPDATE")
    PointsSubsidyRecord selectByOrderItemIdForUpdate(@Param("orderItemId") Long orderItemId);

    /**
     * 已预留未释放的准备金台账合计，用于与 platform_account.reserved_amount 对账
     */
    @Select("SELECT COALESCE(SUM(reserve_amount), 0) FROM points_subsidy_record "
            + "WHERE reserve_status = 'RESERVED'")
    BigDecimal sumReservedAmount();

    /**
     * 退款冲回：仅允许已结算、已释放且尚未关联退款申请的台账，
     * 条件更新为 REVERSED 并回填退款申请；不触碰准备金余额。
     *
     * <p>影响行数为 0 表示状态不符或已被其他退款申请冲回，调用方必须回滚。</p>
     */
    @Update("UPDATE points_subsidy_record "
            + "SET status = 'REVERSED', "
            + "    reversed_at = NOW(), "
            + "    return_request_id = #{returnRequestId} "
            + "WHERE id = #{id} "
            + "  AND status = 'SETTLED' "
            + "  AND reserve_status = 'RELEASED' "
            + "  AND return_request_id IS NULL")
    int markReversed(
            @Param("id") Long id,
            @Param("returnRequestId") Long returnRequestId
    );

    /**
     * 结算释放：仅允许 RESERVED 条件更新为 RELEASED，并回填结算记录。
     *
     * <p>影响行数为 0 表示台账不存在、已被并发释放或状态不是 RESERVED，
     * 调用方必须回滚整个结算事务。</p>
     */
    @Update("UPDATE points_subsidy_record "
            + "SET reserve_status = 'RELEASED', "
            + "    status = 'SETTLED', "
            + "    released_at = NOW(), "
            + "    settled_at = NOW(), "
            + "    release_settlement_id = #{settlementRecordId}, "
            + "    settlement_record_id = #{settlementRecordId} "
            + "WHERE id = #{id} AND reserve_status = 'RESERVED'")
    int markReleased(
            @Param("id") Long id,
            @Param("settlementRecordId") Long settlementRecordId
    );
}
