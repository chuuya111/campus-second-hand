package com.campus.backend.dto;

import lombok.Data;

import java.util.List;

/**
 * 商家等级调整历史分页响应。
 */
@Data
public class MerchantLevelHistoryPageResponse {

    private List<MerchantLevelHistoryResponse> list;

    private long total;

    private int page;

    private int size;

    private int totalPages;
}
