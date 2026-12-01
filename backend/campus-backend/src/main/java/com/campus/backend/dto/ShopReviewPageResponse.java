package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 店铺公开评价分页响应，统计字段与店铺信息保持同一 A9 口径。
 */
@Data
public class ShopReviewPageResponse {

    private List<ShopReviewView> list;

    private long total;

    private int page;

    private int size;

    private int totalPages;

    private long reviewCount;

    private long validReviewCount;

    private BigDecimal positiveRate;

    private BigDecimal satisfactionRate;

    private BigDecimal averageRating;
}
