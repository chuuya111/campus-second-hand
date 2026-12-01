
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("platform_account")
public class PlatformAccount {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("account_name")
    private String accountName;

    private BigDecimal balance;

    /**
     * 已收款但尚未结算给商家的买家现金（托管负债）
     *
     * <p>迁移批准前数据库尚无该列，BaseMapper 查询不选择该字段，
     * 避免影响现有平台账户功能；准备金服务通过显式 SQL 读取。</p>
     */
    @TableField(value = "held_amount", select = false)
    private BigDecimal heldAmount;

    /**
     * 已预留、尚未释放的积分补贴准备金
     */
    @TableField(value = "reserved_amount", select = false)
    private BigDecimal reservedAmount;

    /**
     * 迁移时点平台现金余额基线
     */
    @TableField(value = "opening_balance", select = false)
    private BigDecimal openingBalance;

    @TableField(value = "opening_held_amount", select = false)
    private BigDecimal openingHeldAmount;

    @TableField(value = "opening_reserved_amount", select = false)
    private BigDecimal openingReservedAmount;

    @TableField(value = "opening_at", select = false)
    private LocalDateTime openingAt;

    /**
     * 迁移时点平台流水ID水位线，对账只统计 id 大于该值的流水
     */
    @TableField(value = "opening_flow_id", select = false)
    private Long openingFlowId;

    @TableField("updated_at")
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getAccountName() {
        return accountName;
    }

    public void setAccountName(String accountName) {
        this.accountName = accountName;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    public BigDecimal getHeldAmount() {
        return heldAmount;
    }

    public void setHeldAmount(BigDecimal heldAmount) {
        this.heldAmount = heldAmount;
    }

    public BigDecimal getReservedAmount() {
        return reservedAmount;
    }

    public void setReservedAmount(BigDecimal reservedAmount) {
        this.reservedAmount = reservedAmount;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public void setOpeningBalance(BigDecimal openingBalance) {
        this.openingBalance = openingBalance;
    }

    public BigDecimal getOpeningHeldAmount() {
        return openingHeldAmount;
    }

    public void setOpeningHeldAmount(BigDecimal openingHeldAmount) {
        this.openingHeldAmount = openingHeldAmount;
    }

    public BigDecimal getOpeningReservedAmount() {
        return openingReservedAmount;
    }

    public void setOpeningReservedAmount(BigDecimal openingReservedAmount) {
        this.openingReservedAmount = openingReservedAmount;
    }

    public LocalDateTime getOpeningAt() {
        return openingAt;
    }

    public void setOpeningAt(LocalDateTime openingAt) {
        this.openingAt = openingAt;
    }

    public Long getOpeningFlowId() {
        return openingFlowId;
    }

    public void setOpeningFlowId(Long openingFlowId) {
        this.openingFlowId = openingFlowId;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
