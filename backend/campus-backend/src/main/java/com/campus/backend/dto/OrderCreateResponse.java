
package com.campus.backend.dto;

import java.math.BigDecimal;
import java.util.List;

public class OrderCreateResponse {

    private Long orderId;

    private String orderNo;

    private BigDecimal totalAmount;

    private String status;

    private List<MerchantOrderResponse> merchantOrders;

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

    public List<MerchantOrderResponse> getMerchantOrders() {
        return merchantOrders;
    }

    public void setMerchantOrders(List<MerchantOrderResponse> merchantOrders) {
        this.merchantOrders = merchantOrders;
    }
}
