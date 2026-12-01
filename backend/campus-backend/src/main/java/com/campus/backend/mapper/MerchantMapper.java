package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.dto.AdminMerchantResponse;
import com.campus.backend.entity.Merchant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MerchantMapper extends BaseMapper<Merchant> {

    String ADMIN_MERCHANT_SELECT =
            "SELECT m.id AS id, m.user_id AS userId, u.username AS username, "
                    + "m.shop_name AS shopName, m.audit_status AS auditStatus, "
                    + "m.level AS level, m.fee_rate AS feeRate, "
                    + "m.satisfaction_rate AS satisfactionRate, "
                    + "m.created_at AS createdAt "
                    + "FROM merchant m "
                    + "JOIN sys_user u ON u.id = m.user_id ";

    String ADMIN_MERCHANT_WHERE =
            "<where>"
                    + "<if test=\"keyword != null\">"
                    + " AND (m.shop_name LIKE CONCAT('%', #{keyword}, '%') "
                    + "OR u.username LIKE CONCAT('%', #{keyword}, '%'))"
                    + "</if>"
                    + "<if test=\"level != null\"> AND m.level = #{level}</if>"
                    + "<if test=\"status != null\"> AND m.audit_status = #{status}</if>"
                    + "</where>";

    /**
     * 管理员商家列表：支持名称/关联用户关键字、等级、状态筛选与分页。
     */
    @Select("<script>" + ADMIN_MERCHANT_SELECT + ADMIN_MERCHANT_WHERE
            + " ORDER BY m.id DESC LIMIT #{offset}, #{size}</script>")
    List<AdminMerchantResponse> selectAdminMerchants(
            @Param("keyword") String keyword,
            @Param("level") Integer level,
            @Param("status") String status,
            @Param("offset") long offset,
            @Param("size") int size);

    /**
     * 管理员商家列表总数。
     */
    @Select("<script>SELECT COUNT(*) FROM merchant m "
            + "JOIN sys_user u ON u.id = m.user_id "
            + ADMIN_MERCHANT_WHERE + "</script>")
    long countAdminMerchants(
            @Param("keyword") String keyword,
            @Param("level") Integer level,
            @Param("status") String status);

    /**
     * 按商家ID查询管理员列表项（调级后返回最新数据）。
     */
    @Select(ADMIN_MERCHANT_SELECT + "WHERE m.id = #{merchantId}")
    AdminMerchantResponse selectAdminMerchantById(
            @Param("merchantId") Long merchantId);

    /**
     * 自动评估任务分页扫描已审核通过的商家 ID，按 ID 游标前进。
     */
    @Select("SELECT id FROM merchant "
            + "WHERE audit_status = 'APPROVED' AND id > #{cursor} "
            + "ORDER BY id ASC LIMIT #{limit}")
    List<Long> selectApprovedMerchantIds(
            @Param("cursor") long cursor,
            @Param("limit") int limit);
}
