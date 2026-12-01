package com.campus.backend.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;

/**
 * 删除用户前的关联数据检查。
 *
 * <p>只做只读统计和删除空钱包，不修改任何历史业务数据。</p>
 */
@Mapper
public interface UserReferenceMapper {

    @Select("SELECT COUNT(*) FROM orders WHERE user_id = #{userId}")
    long countOrders(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM merchant WHERE user_id = #{userId}")
    long countMerchants(@Param("userId") Long userId);

    @Select("SELECT balance FROM wallet WHERE user_id = #{userId}")
    BigDecimal selectWalletBalance(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM wallet_record WHERE user_id = #{userId}")
    long countWalletRecords(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM return_request WHERE user_id = #{userId}")
    long countReturnRequests(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM review "
            + "WHERE reviewer_id = #{userId} OR reviewee_id = #{userId}")
    long countReviews(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM points_record WHERE user_id = #{userId}")
    long countPointsRecords(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM user_audit WHERE user_id = #{userId}")
    long countUserAudits(@Param("userId") Long userId);

    @Delete("DELETE FROM wallet WHERE user_id = #{userId} AND balance = 0")
    int deleteEmptyWallet(@Param("userId") Long userId);
}
