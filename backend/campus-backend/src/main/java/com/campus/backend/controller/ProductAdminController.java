
package com.campus.backend.controller;

import com.campus.backend.entity.Product;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.service.ProductService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/products")
public class ProductAdminController {

    private final ProductService productService;

    public ProductAdminController(ProductService productService) {
        this.productService = productService;
    }

    /**
     * 管理员查询待审核商品
     */
    @GetMapping("/pending")
    public Map<String, Object> getPendingProducts(
            @RequestHeader("Authorization") String authorization) {

        String token = getToken(authorization);

        List<Product> products =
                productService.getPendingProducts(token);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询成功");
        result.put("data", products);

        return result;
    }

    /**
     * 管理员审核商品
     */
    @PutMapping("/{id}/audit")
    public Map<String, Object> auditProduct(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id,
            @RequestParam String status,
            @RequestParam(required = false) String remark) {

        String token = getToken(authorization);

        productService.auditProduct(
                token, id, status, remark
        );

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message",
                "APPROVED".equals(status)
                        ? "商品审核通过"
                        : "商品审核已拒绝");

        return result;
    }

    /**
     * 提取 Bearer Token
     */
    private String getToken(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        String token = authorization.substring(7).trim();

        if (token.isEmpty()) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        return token;
    }
}
