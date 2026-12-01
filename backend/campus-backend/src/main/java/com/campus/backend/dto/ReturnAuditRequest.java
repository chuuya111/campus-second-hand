package com.campus.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 商家审核退货请求。
 */
@Data
public class ReturnAuditRequest {

    @NotBlank(message = "审核结果不能为空")
    @Pattern(
            regexp = "^(APPROVED|REJECTED)$",
            message = "审核结果只能为 APPROVED 或 REJECTED"
    )
    private String decision;

    @Size(max = 500, message = "审核备注不能超过500字")
    private String remark;
}
