
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("order_no")
    private String orderNo;

    @TableField("user_id")
    private Long userId;

    @TableField("total_amount")
    private BigDecimal totalAmount;

    // PENDING：待支付，PAID：已支付，COMPLETED：已完成
    // CANCELLED：已取消，REFUNDING：退款中，REFUNDED：已退款
    private String status;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("paid_at")
    private LocalDateTime paidAt;

    @TableField("completed_at")
    private LocalDateTime completedAt;

    /**
     * 买家侧移除标记：0 未移除，1 已从买家普通订单列表移除。
     * 仅用于买家列表过滤，不改变订单状态、金额与历史记录。
     */
    @TableField("buyer_removed")
    private Integer buyerRemoved;

    /**
     * 买家执行移除的时间，仅用于追溯。
     */
    @TableField("buyer_removed_at")
    private LocalDateTime buyerRemovedAt;

    /*
     * 以下字段对应 s11 迁移草案新增列。迁移尚未执行，数据库当前没有这些列，
     * 因此 BaseMapper 查询不选择它们，避免影响现有订单查询与测试；
     * 批次2支付接入时使用显式 SQL 读写。
     */

    /**
     * 本单使用积分数量（int NOT NULL DEFAULT 0）
     */
    @TableField(value = "points_used", select = false)
    private Integer pointsUsed;

    /**
     * 本单积分抵扣金额（decimal(10,2) NOT NULL DEFAULT 0.00）
     */
    @TableField(value = "points_discount_amount", select = false)
    private BigDecimal pointsDiscountAmount;

    /**
     * 本单实际现金支付金额（decimal(10,2) NULL，历史数据由迁移回填）
     */
    @TableField(value = "cash_pay_amount", select = false)
    private BigDecimal cashPayAmount;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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

    public LocalDateTime getPaidAt() {
        return paidAt;
    }

    public void setPaidAt(LocalDateTime paidAt) {
        this.paidAt = paidAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public Integer getBuyerRemoved() {
        return buyerRemoved;
    }

    public void setBuyerRemoved(Integer buyerRemoved) {
        this.buyerRemoved = buyerRemoved;
    }

    public LocalDateTime getBuyerRemovedAt() {
        return buyerRemovedAt;
    }

    public void setBuyerRemovedAt(LocalDateTime buyerRemovedAt) {
        this.buyerRemovedAt = buyerRemovedAt;
    }

    public Integer getPointsUsed() {
        return pointsUsed;
    }

    public void setPointsUsed(Integer pointsUsed) {
        this.pointsUsed = pointsUsed;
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
}
