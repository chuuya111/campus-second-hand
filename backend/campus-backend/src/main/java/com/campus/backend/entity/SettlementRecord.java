
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("settlement_record")
public class SettlementRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    // 关联 order_item.id，数据库有唯一约束，一个订单明细只能结算一次
    @TableField("order_item_id")
    private Long orderItemId;

    // 关联 merchant.id
    @TableField("merchant_id")
    private Long merchantId;

    // 结算金额，取自订单明细快照
    @TableField("total_amount")
    private BigDecimal totalAmount;

    // 结算时的商家平台费率快照
    @TableField("fee_rate")
    private BigDecimal feeRate;

    // 平台手续费金额
    @TableField("fee_amount")
    private BigDecimal feeAmount;

    // 商家实际到账金额
    @TableField("seller_amount")
    private BigDecimal sellerAmount;

    // PENDING：待结算，SETTLED：已结算
    private String status;

    @TableField("settled_at")
    private LocalDateTime settledAt;

    @TableField("created_at")
    private LocalDateTime createdAt;

    /*
     * 以下字段对应 s11 迁移草案新增列，迁移未执行前不参与 BaseMapper 查询。
     */

    /**
     * 结算时明细积分抵扣快照（decimal(10,2) NOT NULL DEFAULT 0.00）
     */
    @TableField(value = "points_discount_amount", select = false)
    private BigDecimal pointsDiscountAmount;

    /**
     * 结算时明细实付现金快照（decimal(10,2) NULL）
     */
    @TableField(value = "cash_pay_amount", select = false)
    private BigDecimal cashPayAmount;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrderItemId() {
        return orderItemId;
    }

    public void setOrderItemId(Long orderItemId) {
        this.orderItemId = orderItemId;
    }

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public BigDecimal getFeeRate() {
        return feeRate;
    }

    public void setFeeRate(BigDecimal feeRate) {
        this.feeRate = feeRate;
    }

    public BigDecimal getFeeAmount() {
        return feeAmount;
    }

    public void setFeeAmount(BigDecimal feeAmount) {
        this.feeAmount = feeAmount;
    }

    public BigDecimal getSellerAmount() {
        return sellerAmount;
    }

    public void setSellerAmount(BigDecimal sellerAmount) {
        this.sellerAmount = sellerAmount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getSettledAt() {
        return settledAt;
    }

    public void setSettledAt(LocalDateTime settledAt) {
        this.settledAt = settledAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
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
