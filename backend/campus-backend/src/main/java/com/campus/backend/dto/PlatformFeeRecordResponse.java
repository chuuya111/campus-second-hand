package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 平台手续费明细行，全部取自 settlement_record 结算快照。
 */
@Data
public class PlatformFeeRecordResponse {

    private Long settlementRecordId;

    private Long orderId;

    private String orderNo;

    private String subOrderNo;

    private Long merchantId;

    private String shopName;

    private BigDecimal totalAmount;

    private BigDecimal feeRate;

    private BigDecimal feeAmount;

    private BigDecimal sellerAmount;

    private LocalDateTime settledAt;
}
