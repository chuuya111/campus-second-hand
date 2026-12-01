
package com.campus.backend.dto;

public class CartSelectRequest {

    // 1：勾选，0：取消勾选
    private Integer selected;

    public Integer getSelected() {
        return selected;
    }

    public void setSelected(Integer selected) {
        this.selected = selected;
    }
}
