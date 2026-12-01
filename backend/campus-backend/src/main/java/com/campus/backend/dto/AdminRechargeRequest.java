package com.campus.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 管理员指定用户充值请求。
 * requestNo 由客户端生成，用于同一充值请求的幂等控制。
 */
@Data
public class AdminRechargeRequest {

    @NotNull(message = "目标用户ID不能为空")
    private Long targetUserId;

    @NotNull(message = "充值金额不能为空")
    @DecimalMin(value = "0.01", message = "充值金额必须大于0")
    @Digits(integer = 8, fraction = 2, message = "充值金额最多两位小数")
    private BigDecimal amount;

    @NotBlank(message = "充值请求号不能为空")
    @Pattern(
            regexp = "^[A-Za-z0-9_-]{8,40}$",
            message = "充值请求号必须为8-40位字母、数字、下划线或短横线"
    )
    private String requestNo;
}
