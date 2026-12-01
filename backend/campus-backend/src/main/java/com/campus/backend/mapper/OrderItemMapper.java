
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.OrderItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItem> {

    /**
     * 按商家子订单 ID 集合、明细 ID 升序锁定全部订单明细。
     *
     * <p>支付流程统一锁顺序：主订单 → 子订单 → 明细（ID 升序）→ 钱包 → 积分 → 平台账户。</p>
     */
    @Select("<script>"
            + "SELECT * FROM order_item WHERE merchant_order_id IN "
            + "<foreach collection='merchantOrderIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id FOR UPDATE"
            + "</script>")
    List<OrderItem> selectByMerchantOrderIdsForUpdate(
            @Param("merchantOrderIds") List<Long> merchantOrderIds
    );

    /**
     * 按商家子订单 ID 集合查询全部明细（不加锁，仅供只读查询使用）。
     */
    @Select("<script>"
            + "SELECT * FROM order_item WHERE merchant_order_id IN "
            + "<foreach collection='merchantOrderIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id"
            + "</script>")
    List<OrderItem> selectByMerchantOrderIds(
            @Param("merchantOrderIds") List<Long> merchantOrderIds
    );

    /**
     * 支付成功后写入明细积分抵扣、实付现金与使用积分（仅在积分抵扣支付路径使用）。
     */
    @Update("UPDATE order_item SET points_discount_amount = #{pointsDiscountAmount}, "
            + "cash_pay_amount = #{cashPayAmount}, "
            + "points_used = #{pointsUsed} "
            + "WHERE id = #{id}")
    int updatePointsAmounts(
            @Param("id") Long id,
            @Param("pointsDiscountAmount") BigDecimal pointsDiscountAmount,
            @Param("cashPayAmount") BigDecimal cashPayAmount,
            @Param("pointsUsed") Integer pointsUsed
    );

    /**
     * 按明细 ID 加锁并读取全部字段（含积分发放相关新增列）。
     */
    @Select("SELECT * FROM order_item WHERE id = #{id} FOR UPDATE")
    OrderItem selectByIdWithPointsForUpdate(@Param("id") Long id);

    /**
     * 积分发放条件更新：只允许 NONE → GRANTED，保证同一明细只发放一次。
     */
    @Update("UPDATE order_item "
            + "SET points_grant_status = 'GRANTED', "
            + "    points_granted = #{pointsGranted}, "
            + "    points_granted_at = #{grantedAt} "
            + "WHERE id = #{id} AND points_grant_status = 'NONE'")
    int markGranted(
            @Param("id") Long id,
            @Param("pointsGranted") Integer pointsGranted,
            @Param("grantedAt") LocalDateTime grantedAt
    );

    /**
     * 退款通过时终止未发放明细：只允许 NONE → SKIPPED。
     */
    @Update("UPDATE order_item SET points_grant_status = 'SKIPPED' "
            + "WHERE id = #{id} AND points_grant_status = 'NONE'")
    int markSkipped(@Param("id") Long id);

    /**
     * 退款通过时扣回已发积分：只允许 GRANTED → CLAWED_BACK。
     */
    @Update("UPDATE order_item "
            + "SET points_grant_status = 'CLAWED_BACK', "
            + "    points_clawed_back = points_granted, "
            + "    points_clawed_back_at = #{clawedBackAt} "
            + "WHERE id = #{id} AND points_grant_status = 'GRANTED'")
    int markClawedBack(
            @Param("id") Long id,
            @Param("clawedBackAt") LocalDateTime clawedBackAt
    );

    /**
     * 扫描到期待发放明细：子订单已完成满 24 小时、明细状态 NONE、
     * 且不存在 PENDING/APPROVED 退款申请；按 ID 游标分页。
     */
    @Select("SELECT oi.id FROM order_item oi "
            + "JOIN merchant_order mo ON oi.merchant_order_id = mo.id "
            + "WHERE oi.points_grant_status = 'NONE' "
            + "  AND mo.status = 'COMPLETED' "
            + "  AND mo.completed_at IS NOT NULL "
            + "  AND mo.completed_at <= #{cutoff} "
            + "  AND oi.id > #{cursor} "
            + "  AND NOT EXISTS (SELECT 1 FROM return_request rr "
            + "                  WHERE rr.order_item_id = oi.id "
            + "                    AND rr.status IN ('PENDING','APPROVED')) "
            + "ORDER BY oi.id LIMIT #{limit}")
    List<Long> selectGrantCandidateIds(
            @Param("cutoff") LocalDateTime cutoff,
            @Param("cursor") long cursor,
            @Param("limit") int limit
    );
}
