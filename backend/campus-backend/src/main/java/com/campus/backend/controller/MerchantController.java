
package com.campus.backend.controller;

import com.campus.backend.dto.MerchantApplyRequest;
import com.campus.backend.entity.Merchant;
import com.campus.backend.service.MerchantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/merchant")
public class MerchantController {

    private final MerchantService merchantService;

    public MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    // 提取 Bearer Token
    private String extractToken(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new IllegalArgumentException("请提供有效的登录凭证");
        }

        return authorization.substring(7);
    }

    // 商家入驻申请
    @PostMapping("/apply")
    public ResponseEntity<?> apply(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @Valid @RequestBody MerchantApplyRequest request) {

        try {
            String token = extractToken(authorization);

            Merchant merchant = merchantService.apply(token, request);

            Map<String, Object> result = new HashMap<>();
            result.put("message", "商家入驻申请提交成功");
            result.put("data", merchant);

            return ResponseEntity.ok(result);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    // 查询自己的商家申请
    @GetMapping("/me")
    public ResponseEntity<?> getMyApplication(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        try {
            String token = extractToken(authorization);

            Merchant merchant =
                    merchantService.getMyApplication(token);

            if (merchant == null) {
                Map<String, String> result = new HashMap<>();
                result.put("message", "你还没有提交商家申请");
                return ResponseEntity.ok(result);
            }

            return ResponseEntity.ok(merchant);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    private ResponseEntity<Map<String, String>> errorResponse(
            String message) {

        Map<String, String> result = new HashMap<>();
        result.put("message", message);

        return ResponseEntity.badRequest().body(result);
    }
}
