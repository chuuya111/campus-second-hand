package com.campus.backend.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 商家“待评价买家”任务。
 */
@Data
public class MerchantReviewTask {

    private Long orderItemId;

    private Long orderId;

    private String orderNo;

    private Long merchantOrderId;

    private String subOrderNo;

    private Long productId;

    private String productName;

    private Long buyerId;

    private String buyerName;

    private LocalDateTime completedAt;

    private Boolean reviewed;

    private Long reviewId;

    private Integer rating;

    private String content;

    private Boolean reviewable;

    private String blockedReason;
}
