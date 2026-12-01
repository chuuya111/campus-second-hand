
package com.campus.backend.dto;

import java.util.List;

public class OrderCreateRequest {

    // 可选：指定要结算的购物车记录 ID
    // 不传时默认结算当前用户所有 selected = 1 的记录
    private List<Long> cartItemIds;

    public List<Long> getCartItemIds() {
        return cartItemIds;
    }

    public void setCartItemIds(List<Long> cartItemIds) {
        this.cartItemIds = cartItemIds;
    }
}
