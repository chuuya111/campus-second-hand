package com.campus.backend.dto;

import java.time.LocalDateTime;

public class PointsAccountResponse {

    private Long userId;

    /**
     * 有符号余额，可能为负
     */
    private Integer balance;

    /**
     * 可用积分 = max(balance, 0)
     */
    private Integer availablePoints;

    /**
     * 是否处于欠积分状态
     */
    private Boolean negative;

    private LocalDateTime updatedAt;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getBalance() {
        return balance;
    }

    public void setBalance(Integer balance) {
        this.balance = balance;
    }

    public Integer getAvailablePoints() {
        return availablePoints;
    }

    public void setAvailablePoints(Integer availablePoints) {
        this.availablePoints = availablePoints;
    }

    public Boolean getNegative() {
        return negative;
    }

    public void setNegative(Boolean negative) {
        this.negative = negative;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
