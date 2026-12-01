package com.campus.backend.controller;

import com.campus.backend.dto.PointsAccountResponse;
import com.campus.backend.dto.PointsRecordPageResponse;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.service.PointsAccountService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 积分只读查询接口。
 *
 * <p>用户身份一律从 JWT 解析；不提供管理员调账、积分抵扣或积分修改入口。</p>
 */
@RestController
@RequestMapping("/points")
public class PointsController {

    private final PointsAccountService pointsAccountService;

    public PointsController(PointsAccountService pointsAccountService) {
        this.pointsAccountService = pointsAccountService;
    }

    /**
     * 查询当前用户积分账户
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> getAccount(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(value = "userId", required = false)
            Long userId) {

        String token = extractToken(authorization);

        assertSelf(token, userId);

        PointsAccountResponse account = pointsAccountService.getAccount(token);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "查询积分账户成功");
        result.put("data", account);

        return ResponseEntity.ok(result);
    }

    /**
     * 分页查询当前用户积分流水
     */
    @GetMapping("/records")
    public ResponseEntity<Map<String, Object>> getRecords(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(value = "userId", required = false)
            Long userId,
            @RequestParam(required = false)
            Integer page,
            @RequestParam(required = false)
            Integer size) {

        String token = extractToken(authorization);

        assertSelf(token, userId);

        PointsRecordPageResponse records = pointsAccountService.getRecords(
                token,
                page,
                size
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "查询积分流水成功");
        result.put("data", records);

        return ResponseEntity.ok(result);
    }

    /**
     * 只允许查询本人积分；伪造 userId 返回 403
     */
    private void assertSelf(String token, Long requestedUserId) {

        if (requestedUserId == null) {
            return;
        }

        Long currentUserId = pointsAccountService.getCurrentUserId(token);

        if (!requestedUserId.equals(currentUserId)) {
            throw new ForbiddenException("无权查询其他用户积分");
        }
    }

    private String extractToken(String authorization) {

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
