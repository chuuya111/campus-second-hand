
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.MerchantOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MerchantOrderMapper extends BaseMapper<MerchantOrder> {

    /**
     * 将主订单下所有待支付子订单同步标记为已支付
     */
    @Update("UPDATE merchant_order SET status = 'PAID' "
            + "WHERE order_id = #{orderId} AND status = 'PENDING'")
    int markPaidByOrderId(@Param("orderId") Long orderId);

    /**
     * 按 ID 升序锁定主订单下全部商家子订单。
     *
     * <p>支付流程统一锁顺序：主订单 → 子订单（ID 升序）→ 明细（ID 升序）。</p>
     */
    @Select("SELECT * FROM merchant_order WHERE order_id = #{orderId} ORDER BY id FOR UPDATE")
    List<MerchantOrder> selectByOrderIdForUpdate(@Param("orderId") Long orderId);

    /**
     * 支付成功后写入子订单积分抵扣与实付现金快照（仅在积分抵扣支付路径使用）。
     */
    @Update("UPDATE merchant_order SET points_discount_amount = #{pointsDiscountAmount}, "
            + "cash_pay_amount = #{cashPayAmount} "
            + "WHERE id = #{id} AND order_id = #{orderId} AND status = 'PAID'")
    int updatePointsAmounts(
            @Param("id") Long id,
            @Param("orderId") Long orderId,
            @Param("pointsDiscountAmount") java.math.BigDecimal pointsDiscountAmount,
            @Param("cashPayAmount") java.math.BigDecimal cashPayAmount
    );

    /**
     * 锁定商家子订单行
     */
    @Select("SELECT * FROM merchant_order WHERE id = #{id} FOR UPDATE")
    MerchantOrder selectByIdForUpdate(@Param("id") Long id);

    /**
     * 买家确认收货：只有 PAID 子订单可以变为 COMPLETED
     */
    @Update("UPDATE merchant_order SET status = 'COMPLETED', completed_at = #{completedAt} "
            + "WHERE id = #{id} AND status = 'PAID'")
    int confirmReceipt(
            @Param("id") Long id,
            @Param("completedAt") LocalDateTime completedAt
    );

    /**
     * 统计主订单下尚未完成的商家子订单数量
     */
    @Select("SELECT COUNT(*) FROM merchant_order "
            + "WHERE order_id = #{orderId} AND status <> 'COMPLETED'")
    int countUncompletedByOrderId(@Param("orderId") Long orderId);

    /**
     * 子订单全部明细退货通过后标记为已退款
     */
    @Update("UPDATE merchant_order SET status = 'REFUNDED' "
            + "WHERE id = #{id} AND status = 'COMPLETED'")
    int markRefunded(@Param("id") Long id);

    /**
     * 统计主订单下尚未退款的商家子订单数量
     */
    @Select("SELECT COUNT(*) FROM merchant_order "
            + "WHERE order_id = #{orderId} AND status <> 'REFUNDED'")
    int countNotRefundedByOrderId(@Param("orderId") Long orderId);

    /**
     * 按 ID 游标查询达到自动确认收货期限的商家子订单。
     *
     * <p>支付时同一主订单的全部子订单在同一事务内置为 PAID，故以主订单
     * paid_at 作为子订单支付时间；逐个子订单返回，不使用主订单完成时间。</p>
     *
     * <p>afterId 为上一页最后一条子订单 ID，查询严格大于该 ID 的记录，
     * 保证即使前一页存在失败订单，游标也能继续向后推进。</p>
     */
    @Select("SELECT mo.id FROM merchant_order mo "
            + "JOIN orders o ON o.id = mo.order_id "
            + "WHERE mo.status = 'PAID' "
            + "AND o.status = 'PAID' "
            + "AND o.paid_at IS NOT NULL "
            + "AND o.paid_at <= #{cutoff} "
            + "AND mo.id > #{afterId} "
            + "ORDER BY mo.id "
            + "LIMIT #{limit}")
    List<Long> selectAutoConfirmCandidateIds(
            @Param("cutoff") LocalDateTime cutoff,
            @Param("afterId") long afterId,
            @Param("limit") int limit);
}
