package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.Product;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductMapper extends BaseMapper<Product> {

    /**
     * 审核商品：仅当商品仍为 PENDING 时才更新状态
     * 影响行数为 1 表示本次审核成功取得审核权
     */
    @Update("UPDATE product SET status = #{auditStatus} "
            + "WHERE id = #{productId} AND status = 'PENDING' AND deleted = 0")
    int auditPendingProduct(
            @Param("productId") Long productId,
            @Param("auditStatus") String auditStatus
    );

    /**
     * 软删除商品：仅当商品属于该商家、未被删除且不在售时生效
     * 影响行数为 1 表示删除成功
     */
    @Update("UPDATE product SET deleted = 1, deleted_at = NOW() "
            + "WHERE id = #{productId} AND merchant_id = #{merchantId} "
            + "AND deleted = 0 AND status <> 'ON_SALE'")
    int softDeleteProduct(
            @Param("productId") Long productId,
            @Param("merchantId") Long merchantId
    );

    /**
     * 上架商品：仅当商品未被删除、状态允许且有库存时生效
     */
    @Update("UPDATE product SET status = 'ON_SALE' "
            + "WHERE id = #{productId} AND deleted = 0 "
            + "AND status IN ('APPROVED', 'OFF_SALE') AND stock > 0")
    int putOnSaleProduct(@Param("productId") Long productId);

    /**
     * 下架商品：仅当商品未被删除且当前在售时生效
     */
    @Update("UPDATE product SET status = 'OFF_SALE' "
            + "WHERE id = #{productId} AND deleted = 0 "
            + "AND status = 'ON_SALE'")
    int takeOffSaleProduct(@Param("productId") Long productId);

    /**
     * 条件扣减库存
     * 影响行数为 0 表示商品状态变化或库存不足
     */
    @Update("UPDATE product SET stock = stock - #{quantity} "
            + "WHERE id = #{productId} AND status = 'ON_SALE' AND deleted = 0 "
            + "AND stock >= #{quantity}")
    int deductStock(
            @Param("productId") Long productId,
            @Param("quantity") Integer quantity
    );

    /**
     * 恢复库存（取消订单时使用，不限制商品当前状态）
     */
    @Update("UPDATE product SET stock = stock + #{quantity} "
            + "WHERE id = #{productId}")
    int restoreStock(
            @Param("productId") Long productId,
            @Param("quantity") Integer quantity
    );

    /**
     * 支付成功后增加商品销量
     */
    @Update("UPDATE product SET sales = sales + #{quantity} "
            + "WHERE id = #{productId}")
    int increaseSales(
            @Param("productId") Long productId,
            @Param("quantity") Integer quantity
    );
}
