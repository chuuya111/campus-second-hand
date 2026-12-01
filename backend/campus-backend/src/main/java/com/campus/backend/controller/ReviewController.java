package com.campus.backend.controller;

import com.campus.backend.dto.MerchantReviewTaskPageResponse;
import com.campus.backend.dto.ReviewCreateRequest;
import com.campus.backend.dto.ReviewPageResponse;
import com.campus.backend.dto.ReviewSummary;
import com.campus.backend.dto.ReviewView;
import com.campus.backend.service.ReviewService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 评价接口。
 *
 * <p>写接口只从 Authorization 解析当前用户，请求体不接受评价人/被评价人身份。</p>
 */
@RestController
@RequestMapping("/reviews")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    /**
     * 买家评价商家（同时作为商品评价）。
     */
    @PostMapping("/buyer")
    public ResponseEntity<Map<String, Object>> createBuyerReview(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @Valid @RequestBody ReviewCreateRequest request) {

        ReviewView review = reviewService.createBuyerReview(
                authorization, request);

        return ok("评价成功", review);
    }

    /**
     * 商家评价买家。
     */
    @PostMapping("/merchant")
    public ResponseEntity<Map<String, Object>> createMerchantReview(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @Valid @RequestBody ReviewCreateRequest request) {

        ReviewView review = reviewService.createMerchantReview(
                authorization, request);

        return ok("评价买家成功", review);
    }

    /**
     * 商品评价分页（公开）。
     */
    @GetMapping("/product/{productId}")
    public ResponseEntity<Map<String, Object>> getProductReviews(
            @PathVariable Long productId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ReviewPageResponse response = reviewService.getProductReviews(
                productId, page, size);

        return ok("查询商品评价成功", response);
    }

    /**
     * 商家评价分页 + 满意度（公开）。
     */
    @GetMapping("/merchant/{merchantId}")
    public ResponseEntity<Map<String, Object>> getMerchantReviews(
            @PathVariable Long merchantId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ReviewPageResponse response = reviewService.getMerchantReviews(
                merchantId, page, size);

        return ok("查询商家评价成功", response);
    }

    /**
     * 商家满意度摘要（公开）。
     */
    @GetMapping("/merchant/{merchantId}/summary")
    public ResponseEntity<Map<String, Object>> getMerchantSummary(
            @PathVariable Long merchantId) {

        ReviewSummary summary = reviewService.getMerchantSummary(merchantId);

        return ok("查询商家满意度成功", summary);
    }

    /**
     * 我收到的评价分页。
     *
     * @param reviewType 可选：MERCHANT_TO_BUYER 用于买家好评率
     */
    @GetMapping("/me/received")
    public ResponseEntity<Map<String, Object>> getReceivedReviews(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String reviewType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ReviewPageResponse response = reviewService.getReceivedReviews(
                authorization, reviewType, page, size);

        return ok("查询收到的评价成功", response);
    }

    /**
     * 某订单下的评价（仅订单参与方或管理员）。
     */
    @GetMapping("/order/{orderId}")
    public ResponseEntity<Map<String, Object>> getOrderReviews(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long orderId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ReviewPageResponse response = reviewService.getOrderReviews(
                authorization, orderId, page, size);

        return ok("查询订单评价成功", response);
    }

    /**
     * 商家待评价买家任务分页。
     */
    @GetMapping("/merchant/reviewable")
    public ResponseEntity<Map<String, Object>> getMerchantReviewTasks(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        MerchantReviewTaskPageResponse response =
                reviewService.getMerchantReviewTasks(
                        authorization, page, size);

        return ok("查询待评价买家成功", response);
    }

    private ResponseEntity<Map<String, Object>> ok(
            String message, Object data) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("message", message);
        body.put("data", data);

        return ResponseEntity.ok(body);
    }
}
