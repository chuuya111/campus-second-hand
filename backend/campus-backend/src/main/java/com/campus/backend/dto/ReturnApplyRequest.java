package com.campus.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 买家申请退货请求。
 */
@Data
public class ReturnApplyRequest {

    @NotNull(message = "订单明细ID不能为空")
    private Long orderItemId;

    @NotBlank(message = "退货原因不能为空")
    @Size(max = 1000, message = "退货原因不能超过1000字")
    private String reason;
}
