package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 评价分页响应。
 *
 * <p>merchantId / shopName / satisfactionRate 仅在商品评价、商家评价接口返回，
 * 用于同时展示商家信息与满意度。</p>
 */
@Data
public class ReviewPageResponse {

    private List<ReviewView> list;

    private long total;

    private int page;

    private int size;

    private int totalPages;

    private ReviewSummary summary;

    private Long merchantId;

    private String shopName;

    private BigDecimal satisfactionRate;
}
