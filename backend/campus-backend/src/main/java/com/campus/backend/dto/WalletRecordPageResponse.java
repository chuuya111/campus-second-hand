
package com.campus.backend.dto;

import java.util.List;

public class WalletRecordPageResponse {

    private List<WalletRecordResponse> list;

    private long total;

    private int page;

    private int size;

    private long totalPages;

    public List<WalletRecordResponse> getList() {
        return list;
    }

    public void setList(List<WalletRecordResponse> list) {
        this.list = list;
    }

    public long getTotal() {
        return total;
    }

    public void setTotal(long total) {
        this.total = total;
    }

    public int getPage() {
        return page;
    }

    public void setPage(int page) {
        this.page = page;
    }

    public int getSize() {
        return size;
    }

    public void setSize(int size) {
        this.size = size;
    }

    public long getTotalPages() {
        return totalPages;
    }

    public void setTotalPages(long totalPages) {
        this.totalPages = totalPages;
    }
}
