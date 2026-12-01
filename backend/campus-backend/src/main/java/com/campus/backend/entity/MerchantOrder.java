
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("merchant_order")
public class MerchantOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("order_id")
    private Long orderId;

    // 关联 merchant.id，不是 sys_user.id
    @TableField("merchant_id")
    private Long merchantId;

    @TableField("sub_order_no")
    private String subOrderNo;

    @TableField("total_amount")
    private BigDecimal totalAmount;

    private String status;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("completed_at")
    private LocalDateTime completedAt;

    /*
     * 以下字段对应 s11 迁移草案新增列，迁移未执行前不参与 BaseMapper 查询。
     */

    /**
     * 子订单积分抵扣合计（decimal(10,2) NOT NULL DEFAULT 0.00）
     */
    @TableField(value = "points_discount_amount", select = false)
    private BigDecimal pointsDiscountAmount;

    /**
     * 子订单实付现金合计（decimal(10,2) NULL，历史数据由迁移回填）
     */
    @TableField(value = "cash_pay_amount", select = false)
    private BigDecimal cashPayAmount;

    /**
     * 积分可发放时间：completed_at + 24 小时（datetime NULL）
     */
    @TableField(value = "points_eligible_at", select = false)
    private LocalDateTime pointsEligibleAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public String getSubOrderNo() {
        return subOrderNo;
    }

    public void setSubOrderNo(String subOrderNo) {
        this.subOrderNo = subOrderNo;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public BigDecimal getPointsDiscountAmount() {
        return pointsDiscountAmount;
    }

    public void setPointsDiscountAmount(BigDecimal pointsDiscountAmount) {
        this.pointsDiscountAmount = pointsDiscountAmount;
    }

    public BigDecimal getCashPayAmount() {
        return cashPayAmount;
    }

    public void setCashPayAmount(BigDecimal cashPayAmount) {
        this.cashPayAmount = cashPayAmount;
    }

    public LocalDateTime getPointsEligibleAt() {
        return pointsEligibleAt;
    }

    public void setPointsEligibleAt(LocalDateTime pointsEligibleAt) {
        this.pointsEligibleAt = pointsEligibleAt;
    }
}
