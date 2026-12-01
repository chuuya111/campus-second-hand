
package com.campus.backend.dto;

import java.math.BigDecimal;

public class WalletRechargeRequest {

    // 充值金额，必须大于 0 且不超过单次上限
    private BigDecimal amount;

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
