package com.campus.backend.controller;

import com.campus.backend.dto.ReviewPageResponse;
import com.campus.backend.service.ReviewService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员评价查询。
 */
@RestController
@RequestMapping("/admin/reviews")
public class AdminReviewController {

    private final ReviewService reviewService;

    public AdminReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> listReviews(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String reviewType,
            @RequestParam(required = false) Long merchantId,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Boolean valid,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        ReviewPageResponse response = reviewService.getAdminReviews(
                authorization, reviewType, merchantId, userId, valid, page, size);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("message", "查询评价记录成功");
        body.put("data", response);

        return ResponseEntity.ok(body);
    }
}
