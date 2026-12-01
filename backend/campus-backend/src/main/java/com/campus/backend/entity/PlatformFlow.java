
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("platform_flow")
public class PlatformFlow {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("platform_account_id")
    private Long platformAccountId;

    @TableField("order_id")
    private Long orderId;

    @TableField("settlement_record_id")
    private Long settlementRecordId;

    // 正数表示平台入账，负数表示平台出账
    private BigDecimal amount;

    // ORDER_PAYMENT / MERCHANT_SETTLEMENT / PLATFORM_ADJUSTMENT
    @TableField("record_type")
    private String recordType;

    @TableField("balance_before")
    private BigDecimal balanceBefore;

    @TableField("balance_after")
    private BigDecimal balanceAfter;

    /**
     * 本笔流水后的托管现金快照
     *
     * <p>迁移批准前数据库尚无该列，BaseMapper 查询不选择该字段；
     * 现有支付/结算/退款只插入流水，空值字段不会写入 SQL。</p>
     */
    @TableField(value = "held_amount_after", select = false)
    private BigDecimal heldAmountAfter;

    /**
     * 本笔流水后的积分补贴准备金快照
     */
    @TableField(value = "reserved_amount_after", select = false)
    private BigDecimal reservedAmountAfter;

    private String description;

    @TableField("created_at")
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPlatformAccountId() {
        return platformAccountId;
    }

    public void setPlatformAccountId(Long platformAccountId) {
        this.platformAccountId = platformAccountId;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getSettlementRecordId() {
        return settlementRecordId;
    }

    public void setSettlementRecordId(Long settlementRecordId) {
        this.settlementRecordId = settlementRecordId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getRecordType() {
        return recordType;
    }

    public void setRecordType(String recordType) {
        this.recordType = recordType;
    }

    public BigDecimal getBalanceBefore() {
        return balanceBefore;
    }

    public void setBalanceBefore(BigDecimal balanceBefore) {
        this.balanceBefore = balanceBefore;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public void setBalanceAfter(BigDecimal balanceAfter) {
        this.balanceAfter = balanceAfter;
    }

    public BigDecimal getHeldAmountAfter() {
        return heldAmountAfter;
    }

    public void setHeldAmountAfter(BigDecimal heldAmountAfter) {
        this.heldAmountAfter = heldAmountAfter;
    }

    public BigDecimal getReservedAmountAfter() {
        return reservedAmountAfter;
    }

    public void setReservedAmountAfter(BigDecimal reservedAmountAfter) {
        this.reservedAmountAfter = reservedAmountAfter;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
