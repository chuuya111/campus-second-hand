
package com.campus.backend.controller;

import com.campus.backend.dto.WalletRecordPageResponse;
import com.campus.backend.dto.WalletResponse;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.service.WalletService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@RestController
@RequestMapping("/wallet")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    /**
     * 查询当前用户钱包余额（首次访问自动初始化）
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> getWallet(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        return handle(() -> {

            WalletResponse wallet = walletService.getWallet(
                    extractToken(authorization)
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询钱包成功");
            result.put("data", wallet);

            return result;
        });
    }

    /**
     * 分页查询当前用户钱包流水
     */
    @GetMapping("/records")
    public ResponseEntity<Map<String, Object>> getRecords(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return handle(() -> {

            WalletRecordPageResponse records = walletService.getRecords(
                    extractToken(authorization),
                    page,
                    size
            );

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("message", "查询钱包流水成功");
            result.put("data", records);

            return result;
        });
    }

    /**
     * 提取 Bearer Token
     */
    private String extractToken(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new UnauthorizedException("请提供有效的登录凭证");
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
