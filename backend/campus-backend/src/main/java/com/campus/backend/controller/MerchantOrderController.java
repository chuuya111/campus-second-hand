
package com.campus.backend.controller;

import com.campus.backend.dto.MerchantOrderDetailResponse;
import com.campus.backend.dto.ReceiptConfirmResponse;
import com.campus.backend.service.MerchantOrderService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@RestController
public class MerchantOrderController {

    private final MerchantOrderService merchantOrderService;

    public MerchantOrderController(MerchantOrderService merchantOrderService) {
        this.merchantOrderService = merchantOrderService;
    }

    /**
     * 商家分页查询自己的子订单
     */
    @GetMapping("/merchant/orders")
    public ResponseEntity<Map<String, Object>> getMerchantOrders(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return handle(() -> {

            Map<String, Object> data = merchantOrderService.getMerchantOrders(
                    extractToken(authorization),
                    status,
                    page,
                    size
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询商家订单成功");
            result.put("data", data);

            return result;
        });
    }

    /**
     * 商家查看自己的子订单详情
     */
    @GetMapping("/merchant/orders/{id}")
    public ResponseEntity<Map<String, Object>> getMerchantOrderDetail(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            MerchantOrderDetailResponse detail =
                    merchantOrderService.getMerchantOrderDetail(
                            extractToken(authorization),
                            id
                    );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询商家订单详情成功");
            result.put("data", detail);

            return result;
        });
    }

    /**
     * 买家确认校园自提收货（id 为 merchant_order.id）
     */
    @PutMapping("/merchant-orders/{id}/confirm-receipt")
    public ResponseEntity<Map<String, Object>> confirmReceipt(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            ReceiptConfirmResponse response =
                    merchantOrderService.confirmReceipt(
                            extractToken(authorization),
                            id
                    );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "确认收货成功");
            result.put("data", response);

            return result;
        });
    }

    /**
     * 提取 Bearer Token
     */
    private String extractToken(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new IllegalArgumentException("请提供有效的登录凭证");
        }

        return authorization.substring(7).trim();
    }

    /**
     * 统一处理业务异常，返回 400 与提示信息
     */
    private ResponseEntity<Map<String, Object>> handle(
            Supplier<Map<String, Object>> action) {

        try {
            return ResponseEntity.ok(action.get());

        } catch (IllegalArgumentException e) {

            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", e.getMessage());
            result.put("data", null);

            return ResponseEntity.badRequest().body(result);
        }
    }
}
