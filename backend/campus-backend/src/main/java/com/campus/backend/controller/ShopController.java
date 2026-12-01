package com.campus.backend.controller;

import com.campus.backend.dto.ProductPageResponse;
import com.campus.backend.dto.ShopInfoResponse;
import com.campus.backend.dto.ShopReviewPageResponse;
import com.campus.backend.service.ShopService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 买家端店铺公开接口（无需登录）。
 *
 * <p>只返回允许公开的 DTO 字段，不直接序列化 Merchant/User/Review 实体。</p>
 */
@RestController
@RequestMapping("/shops")
public class ShopController {

    private final ShopService shopService;

    public ShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    /**
     * 店铺公开资料与信用统计。
     */
    @GetMapping("/{merchantId}")
    public Map<String, Object> getShopInfo(
            @PathVariable Long merchantId) {

        ShopInfoResponse data = shopService.getShopInfo(merchantId);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询店铺信息成功");
        result.put("data", data);

        return result;
    }

    /**
     * 店铺公开评价分页。
     */
    @GetMapping("/{merchantId}/reviews")
    public Map<String, Object> getShopReviews(
            @PathVariable Long merchantId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ShopReviewPageResponse data = shopService.getShopReviews(
                merchantId, page, size);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询店铺评价成功");
        result.put("data", data);

        return result;
    }

    /**
     * 店铺商品分页：status 可选 ON_SALE（默认）/ SOLD / OFF_SALE。
     */
    @GetMapping("/{merchantId}/products")
    public Map<String, Object> getShopProducts(
            @PathVariable Long merchantId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ProductPageResponse data = shopService.getShopProducts(
                merchantId, status, page, size);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "查询店铺商品成功");
        result.put("data", data);

        return result;
    }
}
