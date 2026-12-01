package com.campus.backend.dto;

import lombok.Data;

import java.util.List;

/**
 * 商家待评价买家的分页响应。
 */
@Data
public class MerchantReviewTaskPageResponse {

    private List<MerchantReviewTask> list;

    private long total;

    private int page;

    private int size;

    private int totalPages;
}
