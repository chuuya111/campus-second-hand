package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.MerchantLevelEvaluation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 商家动态等级评估记录查询。
 */
@Mapper
public interface MerchantLevelEvaluationMapper
        extends BaseMapper<MerchantLevelEvaluation> {

    @Select("SELECT * FROM merchant_level_evaluation "
            + "WHERE merchant_id = #{merchantId} AND period = #{period} "
            + "LIMIT 1")
    MerchantLevelEvaluation selectByMerchantAndPeriod(
            @Param("merchantId") Long merchantId,
            @Param("period") String period);

    /**
     * 当前周期之前最近一次评估，用于连续降级风险计数。
     */
    @Select("SELECT * FROM merchant_level_evaluation "
            + "WHERE merchant_id = #{merchantId} AND period < #{period} "
            + "ORDER BY period DESC LIMIT 1")
    MerchantLevelEvaluation selectLatestBefore(
            @Param("merchantId") Long merchantId,
            @Param("period") String period);

    @Select("SELECT * FROM merchant_level_evaluation "
            + "WHERE merchant_id = #{merchantId} "
            + "ORDER BY period DESC, id DESC LIMIT 1")
    MerchantLevelEvaluation selectLatest(@Param("merchantId") Long merchantId);
}
