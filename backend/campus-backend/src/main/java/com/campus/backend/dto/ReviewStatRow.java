package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 评价统计 SQL 中间结果。
 */
@Data
public class ReviewStatRow {

    private Long totalCount;

    private Long validCount;

    private Long positiveCount;

    private BigDecimal averageRating;
}
