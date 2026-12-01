
package com.campus.backend.dto;

/**
 * 订单支付请求。
 *
 * <p>只允许前端提交使用积分数量，抵扣金额与现金支付金额全部由后端计算，
 * 前端提交任何金额字段均不会被采纳。</p>
 */
public class OrderPayRequest {

    /** 使用积分数量，必须为 100 的整数倍；为空按 0 处理 */
    private Integer pointsUsed;

    public Integer getPointsUsed() {
        return pointsUsed;
    }

    public void setPointsUsed(Integer pointsUsed) {
        this.pointsUsed = pointsUsed;
    }
}
