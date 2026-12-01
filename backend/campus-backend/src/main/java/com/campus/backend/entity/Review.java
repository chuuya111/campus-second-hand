package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 买卖双方评价。
 *
 * <p>评价锚点为订单明细 order_item，评价方向由 review_type 区分：
 * BUYER_TO_SELLER（买家评价商家/商品）、MERCHANT_TO_BUYER（商家评价买家）。</p>
 */
@Data
@TableName("review")
public class Review {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("order_item_id")
    private Long orderItemId;

    @TableField("reviewer_id")
    private Long reviewerId;

    @TableField("reviewee_id")
    private Long revieweeId;

    @TableField("review_type")
    private String reviewType;

    private Integer rating;

    private String content;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
