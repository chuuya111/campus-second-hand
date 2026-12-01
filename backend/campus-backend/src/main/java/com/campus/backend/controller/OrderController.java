
package com.campus.backend.controller;

import com.campus.backend.dto.OrderBuyNowRequest;
import com.campus.backend.dto.OrderCreateRequest;
import com.campus.backend.dto.OrderCreateResponse;
import com.campus.backend.dto.OrderDetailResponse;
import com.campus.backend.dto.OrderPayRequest;
import com.campus.backend.dto.OrderPayResponse;
import com.campus.backend.service.OrderService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    /**
     * 创建订单（支持跨商家拆单）
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> createOrder(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody(required = false) OrderCreateRequest request) {

        return handle(() -> {

            OrderCreateResponse order = orderService.createOrder(
                    extractToken(authorization),
                    request
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "订单创建成功，请尽快支付");
            result.put("data", order);

            return result;
        });
    }

    /**
     * 立即购买：不经过购物车，直接为指定商品创建待支付订单
     */
    @PostMapping("/buy-now")
    public ResponseEntity<Map<String, Object>> buyNow(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody(required = false) OrderBuyNowRequest request) {

        return handle(() -> {

            OrderCreateResponse order = orderService.buyNow(
                    extractToken(authorization),
                    request
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "订单创建成功，请尽快支付");
            result.put("data", order);

            return result;
        });
    }

    /**
     * 分页查询我的订单
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> getMyOrders(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) Boolean removed) {

        return handle(() -> {

            Map<String, Object> data = orderService.getMyOrders(
                    extractToken(authorization),
                    status,
                    page,
                    size,
                    removed
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询订单成功");
            result.put("data", data);

            return result;
        });
    }

    /**
     * 查询订单详情
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> getOrderDetail(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            OrderDetailResponse detail = orderService.getOrderDetail(
                    extractToken(authorization),
                    id
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询订单详情成功");
            result.put("data", detail);

            return result;
        });
    }

    /**
     * 取消未支付订单
     */
    @PutMapping("/{id}/cancel")
    public ResponseEntity<Map<String, Object>> cancelOrder(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            orderService.cancelOrder(
                    extractToken(authorization),
                    id
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "订单取消成功");

            return result;
        });
    }

    /**
     * 买家移除自己已取消且从未支付的订单（软删除，不物理删除）
     */
    @PutMapping("/{id}/remove")
    public ResponseEntity<Map<String, Object>> removeOrder(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            orderService.removeBuyerOrder(
                    extractToken(authorization),
                    id
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "订单已移除");

            return result;
        });
    }

    /**
     * 余额支付待支付订单
     */
    @PutMapping("/{id}/pay")
    public ResponseEntity<Map<String, Object>> payOrder(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @RequestBody(required = false) OrderPayRequest request) {

        return handle(() -> {

            OrderPayResponse payResponse = orderService.payOrder(
                    extractToken(authorization),
                    id,
                    request == null ? null : request.getPointsUsed()
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "订单支付成功");
            result.put("data", payResponse);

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

            return ResponseEntity.badRequest().body(result);
        }
    }
}
