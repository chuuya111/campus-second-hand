package com.campus.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理员调整商家等级请求。
 *
 * <p>只接收目标等级与调整原因；手续费率由后端按等级映射计算，
 * 不接受前端传入 feeRate。</p>
 */
@Data
public class MerchantLevelUpdateRequest {

    @NotNull(message = "请选择商家等级")
    @Min(value = 1, message = "商家等级只能为1到5级")
    @Max(value = 5, message = "商家等级只能为1到5级")
    private Integer level;

    @NotBlank(message = "请填写调整原因")
    @Size(max = 255, message = "调整原因不能超过255个字")
    private String reason;
}
