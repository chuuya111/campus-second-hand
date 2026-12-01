
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.Wallet;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface WalletMapper extends BaseMapper<Wallet> {

    /**
     * 按用户查询钱包
     */
    @Select("SELECT * FROM wallet WHERE user_id = #{userId}")
    Wallet selectByUserId(@Param("userId") Long userId);

    /**
     * 按用户查询并锁定钱包行，用于资金变动
     */
    @Select("SELECT * FROM wallet WHERE user_id = #{userId} FOR UPDATE")
    Wallet selectByUserIdForUpdate(@Param("userId") Long userId);

    /**
     * 条件扣减余额
     * 影响行数为 0 表示余额不足或钱包不属于该用户
     */
    @Update("UPDATE wallet SET balance = balance - #{amount} "
            + "WHERE id = #{walletId} AND user_id = #{userId} AND balance >= #{amount}")
    int deductBalance(
            @Param("walletId") Long walletId,
            @Param("userId") Long userId,
            @Param("amount") BigDecimal amount
    );

    /**
     * 增加余额（模拟充值）
     */
    @Update("UPDATE wallet SET balance = balance + #{amount} "
            + "WHERE id = #{walletId} AND user_id = #{userId}")
    int addBalance(
            @Param("walletId") Long walletId,
            @Param("userId") Long userId,
            @Param("amount") BigDecimal amount
    );
}
