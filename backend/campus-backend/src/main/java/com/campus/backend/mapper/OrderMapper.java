
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.AdminOrderListItemResponse;
import com.campus.backend.entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    String ADMIN_ORDER_SELECT =
            "SELECT o.id AS orderId, o.order_no AS orderNo, o.user_id AS buyerId, "
                    + "u.username AS buyerName, o.total_amount AS totalAmount, "
                    + "o.status AS status, o.created_at AS createdAt, "
                    + "o.paid_at AS paidAt, o.completed_at AS completedAt, "
                    + "(SELECT COUNT(*) FROM merchant_order mo "
                    + " WHERE mo.order_id = o.id) AS subOrderCount, "
                    + "(SELECT GROUP_CONCAT(DISTINCT m.shop_name ORDER BY m.shop_name SEPARATOR '、') "
                    + " FROM merchant_order mo JOIN merchant m ON m.id = mo.merchant_id "
                    + " WHERE mo.order_id = o.id) AS merchantNames "
                    + "FROM orders o LEFT JOIN sys_user u ON u.id = o.user_id ";

    String ADMIN_ORDER_WHERE =
            "<where>"
                    + "<if test=\"keyword != null and keyword != ''\">"
                    + " AND (o.order_no LIKE CONCAT('%', #{keyword}, '%') "
                    + "OR u.username LIKE CONCAT('%', #{keyword}, '%'))"
                    + "</if>"
                    + "<if test=\"status != null and status != ''\">"
                    + " AND o.status = #{status}"
                    + "</if>"
                    + "</where>";

    /**
     * 管理员全平台订单分页：不按买家/商家过滤，包含买家已移除标记的订单。
     */
    @Select("<script>" + ADMIN_ORDER_SELECT + ADMIN_ORDER_WHERE
            + " ORDER BY o.id DESC LIMIT #{offset}, #{size}</script>")
    List<AdminOrderListItemResponse> selectAdminOrders(
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("offset") long offset,
            @Param("size") int size);

    /**
     * 管理员全平台订单总数。
     */
    @Select("<script>SELECT COUNT(*) FROM orders o "
            + "LEFT JOIN sys_user u ON u.id = o.user_id "
            + ADMIN_ORDER_WHERE + "</script>")
    long countAdminOrders(
            @Param("keyword") String keyword,
            @Param("status") String status);

    /**
     * 锁定主订单行，用于支付等需要串行化的状态变更
     */
    @Select("SELECT * FROM orders WHERE id = #{orderId} FOR UPDATE")
    Order selectByIdForUpdate(@Param("orderId") Long orderId);

    /**
     * 支付待支付订单
     * 条件更新保证同一订单只会被支付一次
     */
    @Update("UPDATE orders SET status = 'PAID', paid_at = #{paidAt} "
            + "WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING'")
    int payPendingOrder(
            @Param("orderId") Long orderId,
            @Param("userId") Long userId,
            @Param("paidAt") LocalDateTime paidAt
    );

    /**
     * 支付待支付订单（含积分抵扣结果）
     * 条件更新保证同一订单只会被支付一次
     */
    @Update("UPDATE orders SET status = 'PAID', paid_at = #{paidAt}, "
            + "points_used = #{pointsUsed}, "
            + "points_discount_amount = #{pointsDiscountAmount}, "
            + "cash_pay_amount = #{cashPayAmount} "
            + "WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING'")
    int payPendingOrderWithPoints(
            @Param("orderId") Long orderId,
            @Param("userId") Long userId,
            @Param("paidAt") LocalDateTime paidAt,
            @Param("pointsUsed") Integer pointsUsed,
            @Param("pointsDiscountAmount") java.math.BigDecimal pointsDiscountAmount,
            @Param("cashPayAmount") java.math.BigDecimal cashPayAmount
    );

    /**
     * 全部商家子订单完成后，将主订单标记为已完成
     */
    @Update("UPDATE orders SET status = 'COMPLETED', completed_at = #{completedAt} "
            + "WHERE id = #{orderId} AND status = 'PAID'")
    int completeOrder(
            @Param("orderId") Long orderId,
            @Param("completedAt") LocalDateTime completedAt
    );

    /**
     * 全部商家子订单退款完成后，将主订单标记为已退款
     */
    @Update("UPDATE orders SET status = 'REFUNDED' "
            + "WHERE id = #{orderId} AND status = 'COMPLETED'")
    int markRefunded(@Param("orderId") Long orderId);

    /**
     * 取消待支付订单
     * 条件更新保证同一订单只会被取消一次
     */
    @Update("UPDATE orders SET status = 'CANCELLED' "
            + "WHERE id = #{orderId} AND user_id = #{userId} AND status = 'PENDING'")
    int cancelPendingOrder(
            @Param("orderId") Long orderId,
            @Param("userId") Long userId
    );

    /**
     * 买家移除订单（软删除标记）
     *
     * <p>只写入 buyer_removed / buyer_removed_at，不修改订单状态、金额、
     * 支付时间与取消时间；条件中再次校验归属、已取消、从未支付、
     * 未移除且不存在钱包/平台资金流水，避免绕过服务层校验。</p>
     */
    @Update("UPDATE orders SET buyer_removed = 1, buyer_removed_at = #{removedAt} "
            + "WHERE id = #{orderId} AND user_id = #{userId} "
            + "AND status = 'CANCELLED' AND paid_at IS NULL "
            + "AND buyer_removed = 0 "
            + "AND NOT EXISTS (SELECT 1 FROM wallet_record wr WHERE wr.order_id = orders.id) "
            + "AND NOT EXISTS (SELECT 1 FROM platform_flow pf WHERE pf.order_id = orders.id)")
    int markBuyerRemoved(
            @Param("orderId") Long orderId,
            @Param("userId") Long userId,
            @Param("removedAt") LocalDateTime removedAt
    );
}
