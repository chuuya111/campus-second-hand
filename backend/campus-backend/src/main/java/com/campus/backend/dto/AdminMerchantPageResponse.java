package com.campus.backend.dto;

import lombok.Data;

import java.util.List;

/**
 * 管理员商家分页响应。
 */
@Data
public class AdminMerchantPageResponse {

    private List<AdminMerchantResponse> list;

    private long total;

    private int page;

    private int size;

    private int totalPages;
}
