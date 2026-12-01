package com.campus.backend.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 评价创建请求。
 *
 * <p>只接收订单明细、评分与内容；评价人身份由后端从 JWT 解析，
 * 不接受前端传入 reviewerId / revieweeId / merchantId。</p>
 */
@Data
public class ReviewCreateRequest {

    @NotNull(message = "请选择要评价的订单商品")
    private Long orderItemId;

    @NotNull(message = "请填写评分")
    @Min(value = 1, message = "评分必须在1到5之间")
    @Max(value = 5, message = "评分必须在1到5之间")
    private Integer rating;

    @Size(max = 1000, message = "评价内容不能超过1000个字")
    private String content;
}
