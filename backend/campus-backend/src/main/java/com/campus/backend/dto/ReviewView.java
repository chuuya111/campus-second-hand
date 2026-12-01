package com.campus.backend.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评价展示视图。
 *
 * <p>valid 表示该评价对应的订单明细当前是否没有已通过的退款申请；
 * 评价记录本身不会因退款被删除或改写。</p>
 */
@Data
public class ReviewView {

    private Long id;

    private Long orderItemId;

    private Long productId;

    private String productName;

    private Long merchantOrderId;

    private Long merchantId;

    private String shopName;

    private Long reviewerId;

    private String reviewerName;

    private Long revieweeId;

    private String revieweeName;

    private String reviewType;

    private Integer rating;

    private String content;

    private LocalDateTime createdAt;

    private Boolean valid;
}
