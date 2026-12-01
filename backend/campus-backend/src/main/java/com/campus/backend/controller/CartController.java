
package com.campus.backend.controller;

import com.campus.backend.dto.CartAddRequest;
import com.campus.backend.dto.CartBatchDeleteRequest;
import com.campus.backend.dto.CartQuantityRequest;
import com.campus.backend.dto.CartSelectBatchRequest;
import com.campus.backend.dto.CartSelectRequest;
import com.campus.backend.entity.CartItem;
import com.campus.backend.service.CartService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@RestController
@RequestMapping("/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    /**
     * 添加商品到购物车
     */
    @PostMapping("/items")
    public ResponseEntity<Map<String, Object>> addItem(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody CartAddRequest request) {

        return handle(() -> {

            CartItem item = cartService.addItem(
                    extractToken(authorization),
                    request
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "商品已加入购物车");
            result.put("data", item);

            return result;
        });
    }

    /**
     * 查询当前用户的购物车
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> getCart(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        return handle(() -> {

            Map<String, Object> data = cartService.getCart(
                    extractToken(authorization)
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询购物车成功");
            result.put("data", data);

            return result;
        });
    }

    /**
     * 修改购物车商品数量
     */
    @PutMapping("/items/{id}")
    public ResponseEntity<Map<String, Object>> updateQuantity(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @RequestBody CartQuantityRequest request) {

        return handle(() -> {

            cartService.updateQuantity(
                    extractToken(authorization),
                    id,
                    request.getQuantity()
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "购物车数量修改成功");

            return result;
        });
    }

    /**
     * 修改购物车商品勾选状态
     */
    @PutMapping("/items/{id}/select")
    public ResponseEntity<Map<String, Object>> updateSelected(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @RequestBody CartSelectRequest request) {

        return handle(() -> {

            cartService.updateSelected(
                    extractToken(authorization),
                    id,
                    request.getSelected()
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "勾选状态修改成功");

            return result;
        });
    }

    /**
     * 批量修改勾选状态（全选 / 取消全选 / 批量勾选）
     * itemIds 为空时作用于当前用户全部购物车记录
     */
    @PutMapping("/items/select")
    public ResponseEntity<Map<String, Object>> updateSelectedBatch(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody CartSelectBatchRequest request) {

        return handle(() -> {

            int updated = cartService.updateSelectedBatch(
                    extractToken(authorization),
                    request == null ? null : request.getItemIds(),
                    request == null ? null : request.getSelected()
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "勾选状态修改成功");
            result.put("data", updated);

            return result;
        });
    }

    /**
     * 删除单条购物车商品
     */
    @DeleteMapping("/items/{id}")
    public ResponseEntity<Map<String, Object>> deleteItem(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        return handle(() -> {

            cartService.deleteItem(
                    extractToken(authorization),
                    id
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "购物车商品删除成功");

            return result;
        });
    }

    /**
     * 批量删除购物车商品
     */
    @DeleteMapping("/items")
    public ResponseEntity<Map<String, Object>> deleteItems(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody CartBatchDeleteRequest request) {

        return handle(() -> {

            int deleted = cartService.deleteItems(
                    extractToken(authorization),
                    request.getItemIds()
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "批量删除成功");
            result.put("data", deleted);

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
