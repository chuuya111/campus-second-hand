package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.PointsAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PointsAccountMapper extends BaseMapper<PointsAccount> {

    @Select("SELECT * FROM points_account WHERE user_id = #{userId}")
    PointsAccount selectByUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM points_account WHERE user_id = #{userId} FOR UPDATE")
    PointsAccount selectByUserIdForUpdate(@Param("userId") Long userId);

    /**
     * 增加积分；允许余额为负，不做非负限制
     */
    @Update("UPDATE points_account SET balance = balance + #{points}, updated_at = NOW() "
            + "WHERE user_id = #{userId}")
    int addBalance(
            @Param("userId") Long userId,
            @Param("points") int points
    );

    /**
     * 扣减积分；按设计允许扣成负数，不使用 balance >= points 条件
     */
    @Update("UPDATE points_account SET balance = balance - #{points}, updated_at = NOW() "
            + "WHERE user_id = #{userId}")
    int deductBalance(
            @Param("userId") Long userId,
            @Param("points") int points
    );
}
