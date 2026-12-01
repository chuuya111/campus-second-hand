
package com.campus.backend.dto;

import java.time.LocalDateTime;

/**
 * 买家确认收货响应
 */
public class ReceiptConfirmResponse {

    private Long merchantOrderId;

    private String subOrderNo;

    private String merchantOrderStatus;

    private Long orderId;

    private String orderNo;

    private String orderStatus;

    private LocalDateTime completedAt;

    public Long getMerchantOrderId() {
        return merchantOrderId;
    }

    public void setMerchantOrderId(Long merchantOrderId) {
        this.merchantOrderId = merchantOrderId;
    }

    public String getSubOrderNo() {
        return subOrderNo;
    }

    public void setSubOrderNo(String subOrderNo) {
        this.subOrderNo = subOrderNo;
    }

    public String getMerchantOrderStatus() {
        return merchantOrderStatus;
    }

    public void setMerchantOrderStatus(String merchantOrderStatus) {
        this.merchantOrderStatus = merchantOrderStatus;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public String getOrderStatus() {
        return orderStatus;
    }

    public void setOrderStatus(String orderStatus) {
        this.orderStatus = orderStatus;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }
}
