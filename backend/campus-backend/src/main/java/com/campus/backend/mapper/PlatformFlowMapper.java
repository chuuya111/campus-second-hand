
package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.PlatformFlowResponse;
import com.campus.backend.entity.PlatformFlow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface PlatformFlowMapper extends BaseMapper<PlatformFlow> {

    /**
     * 平台资金流水分页，附带主订单号；调整类流水可能没有关联订单。
     */
    @Select("SELECT pf.id AS id, pf.order_id AS orderId, o.order_no AS orderNo, "
            + "pf.amount AS amount, pf.record_type AS recordType, "
            + "pf.balance_before AS balanceBefore, pf.balance_after AS balanceAfter, "
            + "pf.description AS description, pf.created_at AS createdAt "
            + "FROM platform_flow pf "
            + "LEFT JOIN orders o ON o.id = pf.order_id "
            + "ORDER BY pf.id DESC LIMIT #{offset}, #{size}")
    List<PlatformFlowResponse> selectAdminFlows(
            @Param("offset") long offset,
            @Param("size") int size);

    /**
     * 平台资金流水总数。
     */
    @Select("SELECT COUNT(*) FROM platform_flow")
    long countAdminFlows();
}
