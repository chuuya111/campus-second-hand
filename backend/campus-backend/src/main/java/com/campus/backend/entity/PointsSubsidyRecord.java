package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("points_subsidy_record")
public class PointsSubsidyRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("order_id")
    private Long orderId;

    @TableField("merchant_order_id")
    private Long merchantOrderId;

    @TableField("order_item_id")
    private Long orderItemId;

    @TableField("settlement_record_id")
    private Long settlementRecordId;

    @TableField("merchant_id")
    private Long merchantId;

    @TableField("points_used")
    private Integer pointsUsed;

    @TableField("subsidy_amount")
    private BigDecimal subsidyAmount;

    /**
     * ACCRUED / SETTLED / REVERSED
     */
    private String status;

    @TableField("reserve_amount")
    private BigDecimal reserveAmount;

    /**
     * RESERVED / RELEASED
     */
    @TableField("reserve_status")
    private String reserveStatus;

    @TableField("reserved_at")
    private LocalDateTime reservedAt;

    @TableField("released_at")
    private LocalDateTime releasedAt;

    @TableField("release_settlement_id")
    private Long releaseSettlementId;

    @TableField("settled_at")
    private LocalDateTime settledAt;

    @TableField("reversed_at")
    private LocalDateTime reversedAt;

    @TableField("return_request_id")
    private Long returnRequestId;

    @TableField("created_at")
    private LocalDateTime createdAt;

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

    public Long getMerchantOrderId() {
        return merchantOrderId;
    }

    public void setMerchantOrderId(Long merchantOrderId) {
        this.merchantOrderId = merchantOrderId;
    }

    public Long getOrderItemId() {
        return orderItemId;
    }

    public void setOrderItemId(Long orderItemId) {
        this.orderItemId = orderItemId;
    }

    public Long getSettlementRecordId() {
        return settlementRecordId;
    }

    public void setSettlementRecordId(Long settlementRecordId) {
        this.settlementRecordId = settlementRecordId;
    }

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public Integer getPointsUsed() {
        return pointsUsed;
    }

    public void setPointsUsed(Integer pointsUsed) {
        this.pointsUsed = pointsUsed;
    }

    public BigDecimal getSubsidyAmount() {
        return subsidyAmount;
    }

    public void setSubsidyAmount(BigDecimal subsidyAmount) {
        this.subsidyAmount = subsidyAmount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public BigDecimal getReserveAmount() {
        return reserveAmount;
    }

    public void setReserveAmount(BigDecimal reserveAmount) {
        this.reserveAmount = reserveAmount;
    }

    public String getReserveStatus() {
        return reserveStatus;
    }

    public void setReserveStatus(String reserveStatus) {
        this.reserveStatus = reserveStatus;
    }

    public LocalDateTime getReservedAt() {
        return reservedAt;
    }

    public void setReservedAt(LocalDateTime reservedAt) {
        this.reservedAt = reservedAt;
    }

    public LocalDateTime getReleasedAt() {
        return releasedAt;
    }

    public void setReleasedAt(LocalDateTime releasedAt) {
        this.releasedAt = releasedAt;
    }

    public Long getReleaseSettlementId() {
        return releaseSettlementId;
    }

    public void setReleaseSettlementId(Long releaseSettlementId) {
        this.releaseSettlementId = releaseSettlementId;
    }

    public LocalDateTime getSettledAt() {
        return settledAt;
    }

    public void setSettledAt(LocalDateTime settledAt) {
        this.settledAt = settledAt;
    }

    public LocalDateTime getReversedAt() {
        return reversedAt;
    }

    public void setReversedAt(LocalDateTime reversedAt) {
        this.reversedAt = reversedAt;
    }

    public Long getReturnRequestId() {
        return returnRequestId;
    }

    public void setReturnRequestId(Long returnRequestId) {
        this.returnRequestId = returnRequestId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
