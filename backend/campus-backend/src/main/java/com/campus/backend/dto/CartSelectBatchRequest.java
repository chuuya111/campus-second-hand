package com.campus.backend.dto;

import java.util.List;

/**
 * 购物车批量勾选请求。
 *
 * <p>itemIds 为空或不传时，表示对当前用户全部购物车记录生效；
 * selected 只能为 1（勾选）或 0（取消勾选）。</p>
 */
public class CartSelectBatchRequest {

    private List<Long> itemIds;

    private Integer selected;

    public List<Long> getItemIds() {
        return itemIds;
    }

    public void setItemIds(List<Long> itemIds) {
        this.itemIds = itemIds;
    }

    public Integer getSelected() {
        return selected;
    }

    public void setSelected(Integer selected) {
        this.selected = selected;
    }
}
