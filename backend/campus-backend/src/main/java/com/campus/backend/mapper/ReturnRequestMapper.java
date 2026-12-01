package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.ReturnRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ReturnRequestMapper extends BaseMapper<ReturnRequest> {

    /**
     * 按订单明细批量查询退款申请（只读，用于管理员订单详情展示退款状态）。
     */
    @Select("<script>"
            + "SELECT * FROM return_request WHERE order_item_id IN "
            + "<foreach collection='orderItemIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id"
            + "</script>")
    List<ReturnRequest> selectByOrderItemIds(
            @Param("orderItemIds") List<Long> orderItemIds);

    /**
     * 加锁查询会阻塞积分发放的退款申请（待审核或已通过）。
     *
     * <p>在 order_item 行锁之后执行，对唯一索引 order_item_id 的当前读会产生
     * 间隙锁，阻止同一明细并发插入退款申请，保证发放与申请互斥。</p>
     */
    @Select("SELECT id FROM return_request "
            + "WHERE order_item_id = #{orderItemId} AND status IN ('PENDING','APPROVED') "
            + "FOR UPDATE")
    List<Long> selectBlockingIdsForUpdate(@Param("orderItemId") Long orderItemId);

    /**
     * 锁定退货申请行，防止并发重复审核
     */
    @Select("SELECT * FROM return_request WHERE id = #{id} FOR UPDATE")
    ReturnRequest selectByIdForUpdate(@Param("id") Long id);

    /**
     * 条件审核：只有 PENDING 状态可以被审核一次
     */
    @Update("UPDATE return_request SET status = #{status}, "
            + "merchant_remark = #{merchantRemark}, audit_time = #{auditTime} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int auditPending(
            @Param("id") Long id,
            @Param("status") String status,
            @Param("merchantRemark") String merchantRemark,
            @Param("auditTime") LocalDateTime auditTime
    );
}
