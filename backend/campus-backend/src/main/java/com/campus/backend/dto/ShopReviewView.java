package com.campus.backend.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 店铺公开评价视图。
 *
 * <p>评价人已在服务端脱敏，不返回 reviewerId/revieweeId/reviewType 等
 * 内部字段。refunded=true 表示该评价对应的订单明细已通过退货，
 * 仅作展示标记，不参与好评率与满意度统计。</p>
 */
@Data
public class ShopReviewView {

    private Long id;

    private String reviewerName;

    private Integer rating;

    private String content;

    private LocalDateTime createdAt;

    private Long productId;

    private String productName;

    /** 是否计入有效评价（A9 口径） */
    private Boolean valid;

    /** 是否退款交易（valid=false） */
    private Boolean refunded;
}
