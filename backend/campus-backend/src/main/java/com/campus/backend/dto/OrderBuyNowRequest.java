package com.campus.backend.dto;

/**
 * 立即购买请求。
 *
 * <p>只接收商品 ID 与数量，价格、库存与订单金额全部由服务端重新读取计算。</p>
 */
public class OrderBuyNowRequest {

    private Long productId;

    private Integer quantity;

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }
}
