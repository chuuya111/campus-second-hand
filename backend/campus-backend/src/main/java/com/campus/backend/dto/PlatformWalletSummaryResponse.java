package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 管理员查看的平台钱包汇总。
 *
 * <p>余额直接读取 platform_account，手续费收入来自 settlement_record 结算快照，
 * 两者互不相加，避免重复记账。</p>
 */
@Data
public class PlatformWalletSummaryResponse {

    private Long accountId;

    private String accountName;

    private BigDecimal balance;

    private BigDecimal totalFeeIncome;

    private BigDecimal monthFeeIncome;

    private BigDecimal todayFeeIncome;

    private LocalDateTime updatedAt;
}
