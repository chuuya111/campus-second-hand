package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.MerchantLevelHistoryResponse;
import com.campus.backend.entity.MerchantLevelHistory;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 商家等级调整历史查询。
 */
@Mapper
public interface MerchantLevelHistoryMapper extends BaseMapper<MerchantLevelHistory> {

    @Select("SELECT h.id AS id, h.merchant_id AS merchantId, "
            + "h.old_level AS oldLevel, h.new_level AS newLevel, "
            + "h.old_fee_rate AS oldFeeRate, h.new_fee_rate AS newFeeRate, "
            + "h.operator_id AS operatorId, u.username AS operatorName, "
            + "h.change_type AS changeType, "
            + "h.evaluation_period AS evaluationPeriod, "
            + "h.reason AS reason, h.created_at AS createdAt "
            + "FROM merchant_level_history h "
            + "LEFT JOIN sys_user u ON u.id = h.operator_id "
            + "WHERE h.merchant_id = #{merchantId} "
            + "ORDER BY h.created_at DESC, h.id DESC "
            + "LIMIT #{offset}, #{size}")
    List<MerchantLevelHistoryResponse> selectByMerchantId(
            @Param("merchantId") Long merchantId,
            @Param("offset") long offset,
            @Param("size") int size);

    @Select("SELECT COUNT(*) FROM merchant_level_history "
            + "WHERE merchant_id = #{merchantId}")
    long countByMerchantId(@Param("merchantId") Long merchantId);

    /**
     * 最近一次管理员手动调级时间，用于 90 天自动调级保护期判断。
     */
    @Select("SELECT MAX(created_at) FROM merchant_level_history "
            + "WHERE merchant_id = #{merchantId} AND change_type = 'MANUAL'")
    java.time.LocalDateTime selectLastManualChangeAt(
            @Param("merchantId") Long merchantId);
}
