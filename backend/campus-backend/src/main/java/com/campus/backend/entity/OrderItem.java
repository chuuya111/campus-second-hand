
package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("order_item")
public class OrderItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("merchant_order_id")
    private Long merchantOrderId;

    @TableField("product_id")
    private Long productId;

    // 下单时的商品名称快照
    @TableField("product_name")
    private String productName;

    // 下单时的商品单价快照
    private BigDecimal price;

    private Integer quantity;

    // 明细金额 = price × quantity
    private BigDecimal amount;

    @TableField("created_at")
    private LocalDateTime createdAt;

    /*
     * 以下字段对应 s11 迁移草案新增列，迁移未执行前不参与 BaseMapper 查询；
     * 批次2发放与退款接入时通过显式 SQL 读写。
     */

    /**
     * 明细积分抵扣金额（decimal(10,2) NOT NULL DEFAULT 0.00）
     */
    @TableField(value = "points_discount_amount", select = false)
    private BigDecimal pointsDiscountAmount;

    /**
     * 明细实付现金（decimal(10,2) NULL，历史数据由迁移回填）
     */
    @TableField(value = "cash_pay_amount", select = false)
    private BigDecimal cashPayAmount;

    /**
     * 明细分摊使用积分（int NOT NULL DEFAULT 0）
     */
    @TableField(value = "points_used", select = false)
    private Integer pointsUsed;

    /**
     * 积分发放状态（varchar(20) NOT NULL DEFAULT 'NONE'）：
     * NONE / PENDING / GRANTED / SKIPPED / CLAWED_BACK / LEGACY_EXCLUDED
     */
    @TableField(value = "points_grant_status", select = false)
    private String pointsGrantStatus;

    /**
     * 已发放积分（int NOT NULL DEFAULT 0）
     */
    @TableField(value = "points_granted", select = false)
    private Integer pointsGranted;

    /**
     * 已扣回积分（int NOT NULL DEFAULT 0）
     */
    @TableField(value = "points_clawed_back", select = false)
    private Integer pointsClawedBack;

    /**
     * 发放时间（datetime NULL）
     */
    @TableField(value = "points_granted_at", select = false)
    private LocalDateTime pointsGrantedAt;

    /**
     * 扣回时间（datetime NULL）
     */
    @TableField(value = "points_clawed_back_at", select = false)
    private LocalDateTime pointsClawedBackAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getMerchantOrderId() {
        return merchantOrderId;
    }

    public void setMerchantOrderId(Long merchantOrderId) {
        this.merchantOrderId = merchantOrderId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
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

    public Integer getPointsUsed() {
        return pointsUsed;
    }

    public void setPointsUsed(Integer pointsUsed) {
        this.pointsUsed = pointsUsed;
    }

    public String getPointsGrantStatus() {
        return pointsGrantStatus;
    }

    public void setPointsGrantStatus(String pointsGrantStatus) {
        this.pointsGrantStatus = pointsGrantStatus;
    }

    public Integer getPointsGranted() {
        return pointsGranted;
    }

    public void setPointsGranted(Integer pointsGranted) {
        this.pointsGranted = pointsGranted;
    }

    public Integer getPointsClawedBack() {
        return pointsClawedBack;
    }

    public void setPointsClawedBack(Integer pointsClawedBack) {
        this.pointsClawedBack = pointsClawedBack;
    }

    public LocalDateTime getPointsGrantedAt() {
        return pointsGrantedAt;
    }

    public void setPointsGrantedAt(LocalDateTime pointsGrantedAt) {
        this.pointsGrantedAt = pointsGrantedAt;
    }

    public LocalDateTime getPointsClawedBackAt() {
        return pointsClawedBackAt;
    }

    public void setPointsClawedBackAt(LocalDateTime pointsClawedBackAt) {
        this.pointsClawedBackAt = pointsClawedBackAt;
    }
}
