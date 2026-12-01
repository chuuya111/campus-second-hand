
package com.campus.backend.controller;
import org.springframework.web.bind.annotation.RequestParam;
import com.campus.backend.dto.ProductCreateRequest;
import com.campus.backend.entity.Product;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.service.ProductService;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    /**
     * 商家发布商品
     */
    @PostMapping
    public Map<String, Object> createProduct(
            @RequestHeader("Authorization") String authorization,
            @RequestBody ProductCreateRequest request) {

        String token = getToken(authorization);

        Product product = productService.createProduct(token, request);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "商品发布成功，等待管理员审核");
        result.put("data", product);

        return result;
    }

    /**
     * 查询当前商家的商品
     */
    @GetMapping("/my")
    public Map<String, Object> getMyProducts(
            @RequestHeader("Authorization") String authorization) {

        String token = getToken(authorization);

        List<Product> products = productService.getMyProducts(token);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询成功");
        result.put("data", products);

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

    /**
     * 商家修改商品
     */
    @PutMapping("/{id}")
    public Map<String, Object> updateProduct(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id,
            @RequestBody ProductCreateRequest request) {

        String token = getToken(authorization);

        productService.updateProduct(token, id, request);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "商品修改成功，已重新提交审核");

        return result;
    }

    /**
     * 商家删除商品
     */
    @DeleteMapping("/{id}")
    public Map<String, Object> deleteProduct(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        String token = getToken(authorization);

        productService.deleteProduct(token, id);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "商品删除成功");

        return result;
    }

    /**
     * 商家上架商品
     */
    @PutMapping("/{id}/on-sale")
    public Map<String, Object> putOnSale(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        String token = getToken(authorization);

        productService.putOnSale(token, id);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "商品上架成功");

        return result;
    }

    /**
     * 商家下架商品
     */
    @PutMapping("/{id}/off-sale")
    public Map<String, Object> takeOffSale(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        String token = getToken(authorization);

        productService.takeOffSale(token, id);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "商品下架成功");

        return result;
    }
        /**
     * 买家分页查询商品列表
     * 支持分类、关键词、成色筛选和价格排序
     */
    @GetMapping
    public Map<String, Object> getProducts(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String conditionLevel,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询商品成功");
        result.put("data", productService.getOnSaleProducts(
                categoryId,
                keyword,
                conditionLevel,
                sort,
                page,
                size
        ));

        return result;
    }

    /**
     * 买家查询商品详情
     */
    @GetMapping("/{id}")
    public Map<String, Object> getProductDetail(
            @PathVariable Long id) {

        Map<String, Object> product =
                productService.getPublicProductDetail(id);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询商品详情成功");
        result.put("data", product);

        return result;
    }
}
