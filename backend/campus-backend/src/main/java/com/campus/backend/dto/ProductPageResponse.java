package com.campus.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 商品列表分页响应。
 */
@Data
@AllArgsConstructor
public class ProductPageResponse {

    private int page;

    private int size;

    private long total;

    private long totalPages;

    private List<Map<String, Object>> records;
}
