package com.campus.backend.controller;

import com.campus.backend.service.AdminOrderQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员全平台订单查询接口（只读，不改变支付/退款/结算规则）。
 */
@RestController
@RequestMapping("/admin/orders")
public class AdminOrderController {

    private final AdminOrderQueryService adminOrderQueryService;

    public AdminOrderController(AdminOrderQueryService adminOrderQueryService) {

        this.adminOrderQueryService = adminOrderQueryService;
    }

    /**
     * 全平台订单分页：支持订单号/买家用户名关键字与状态筛选。
     */
    @GetMapping
    public Map<String, Object> listOrders(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询成功",
                adminOrderQueryService.listOrders(
                        authorization, keyword, status, page, size)
        );
    }

    /**
     * 订单详情：主订单、子订单与明细（含结算快照与退款状态）。
     */
    @GetMapping("/{orderId}")
    public Map<String, Object> getOrderDetail(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long orderId) {

        return success(
                "查询成功",
                adminOrderQueryService.getOrderDetail(authorization, orderId)
        );
    }

    private Map<String, Object> success(String message, Object data) {

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", message);
        result.put("data", data);

        return result;
    }
}
