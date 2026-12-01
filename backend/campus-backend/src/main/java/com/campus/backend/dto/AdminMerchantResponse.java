package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 管理员商家列表项。
 */
@Data
public class AdminMerchantResponse {

    private Long id;

    private Long userId;

    private String username;

    private String shopName;

    private String auditStatus;

    private Integer level;

    private BigDecimal feeRate;

    private BigDecimal satisfactionRate;

    private LocalDateTime createdAt;
}
