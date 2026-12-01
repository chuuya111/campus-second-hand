
package com.campus.backend.controller;

import com.campus.backend.dto.AdminRechargeRequest;
import com.campus.backend.dto.AdminUserUpdateRequest;
import com.campus.backend.dto.MerchantLevelUpdateRequest;
import com.campus.backend.dto.UserProfileResponse;
import com.campus.backend.dto.WalletResponse;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Merchant;
import com.campus.backend.service.AdminService;
import com.campus.backend.service.MerchantLevelEvaluationService;
import com.campus.backend.service.MerchantService;
import com.campus.backend.service.WalletService;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;
    private final MerchantService merchantService;
    private final MerchantLevelEvaluationService merchantLevelEvaluationService;
    private final WalletService walletService;

    public AdminController(
            AdminService adminService,
            MerchantService merchantService,
            MerchantLevelEvaluationService merchantLevelEvaluationService,
            WalletService walletService) {

        this.adminService = adminService;
        this.merchantService = merchantService;
        this.merchantLevelEvaluationService = merchantLevelEvaluationService;
        this.walletService = walletService;
    }

    // 查询待审核用户
    @GetMapping("/users/pending")
    public ResponseEntity<?> getPendingUsers(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        try {
            String token = extractToken(authorization);
            adminService.checkAdmin(token);

            List<User> users = adminService.getPendingUsers();

            return ResponseEntity.ok(users);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    // 审核用户
    @PutMapping("/users/{id}/status")
    public ResponseEntity<?> auditUser(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @RequestParam String status) {

        try {
            String token = extractToken(authorization);
            adminService.checkAdmin(token);

            adminService.auditUser(id, status);

            Map<String, String> result = new HashMap<>();

            result.put(
                    "message",
                    "ACTIVE".equals(status)
                            ? "用户审核通过"
                            : "用户审核未通过"
            );

            return ResponseEntity.ok(result);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    // 查询待审核商家
    @GetMapping("/merchants/pending")
    public ResponseEntity<?> getPendingMerchants(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        try {
            String token = extractToken(authorization);

            adminService.checkAdmin(token);

            List<Merchant> merchants =
                    merchantService.getPendingMerchants();

            return ResponseEntity.ok(merchants);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    // 审核商家
    @PutMapping("/merchants/{id}/status")
    public ResponseEntity<?> auditMerchant(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @RequestParam String status) {

        try {
            String token = extractToken(authorization);

            adminService.checkAdmin(token);

            merchantService.auditMerchant(id, status);

            Map<String, String> result = new HashMap<>();

            result.put(
                    "message",
                    "APPROVED".equals(status)
                            ? "商家审核通过"
                            : "商家审核拒绝"
            );

            return ResponseEntity.ok(result);

        } catch (IllegalArgumentException e) {
            return errorResponse(e.getMessage());
        }
    }

    // ==================== A8 商家等级管理 ====================

    /**
     * 管理员分页查询商家：支持名称/关联用户关键字、等级、状态筛选。
     */
    @GetMapping("/merchants")
    public Map<String, Object> listMerchants(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer level,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询成功",
                merchantService.listMerchants(
                        authorization, keyword, level, status, page, size)
        );
    }

    /**
     * 管理员手动调整商家等级。
     * 前端只提交等级与原因，费率由后端按等级映射计算。
     */
    @PutMapping("/merchants/{merchantId}/level")
    public Map<String, Object> changeMerchantLevel(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long merchantId,
            @Valid @RequestBody MerchantLevelUpdateRequest request) {

        return success(
                "商家等级调整成功",
                merchantService.changeLevel(authorization, merchantId, request)
        );
    }

    /**
     * 管理员查询商家等级调整历史。
     */
    @GetMapping("/merchants/{merchantId}/level-history")
    public Map<String, Object> getMerchantLevelHistory(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long merchantId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询成功",
                merchantService.getLevelHistory(
                        authorization, merchantId, page, size)
        );
    }

    /**
     * 管理员查看商家动态等级评估详情：当前等级费率、最近评估、近12个月统计与保护期。
     */
    @GetMapping("/merchants/{merchantId}/evaluation")
    public Map<String, Object> getMerchantEvaluation(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long merchantId) {

        return success(
                "查询成功",
                merchantLevelEvaluationService.getEvaluationSummary(
                        authorization, merchantId)
        );
    }

    // ==================== 用户管理 ====================

    // 查询全部用户
    @GetMapping("/users")
    public Map<String, Object> listUsers(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        List<UserProfileResponse> users =
                adminService.listUsers(authorization);

        return success("查询成功", users);
    }

    // 修改用户资料
    @PutMapping("/users/{id}")
    public Map<String, Object> updateUser(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @Valid @RequestBody AdminUserUpdateRequest request) {

        return success(
                "用户资料修改成功",
                adminService.updateUser(authorization, id, request)
        );
    }

    // 删除用户
    @DeleteMapping("/users/{id}")
    public Map<String, Object> deleteUser(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id) {

        adminService.deleteUser(authorization, id);

        return success("用户删除成功", null);
    }

    // ==================== 管理员指定用户充值 ====================

    /**
     * 管理员给指定用户充值。
     * 普通用户调用返回 403；目标用户、金额、幂等请求号均由后端校验。
     */
    @PostMapping("/wallet/recharge")
    public Map<String, Object> rechargeUser(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @Valid @RequestBody AdminRechargeRequest request) {

        User admin = adminService.requireAdmin(authorization);

        WalletResponse wallet = walletService.adminRecharge(admin, request);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("targetUserId", request.getTargetUserId());
        data.put("walletId", wallet.getWalletId());
        data.put("balance", wallet.getBalance());
        data.put("updatedAt", wallet.getUpdatedAt());

        return success("管理员充值成功", data);
    }

    // 提取 Bearer Token
    private String extractToken(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {

            throw new IllegalArgumentException(
                    "请提供有效的登录凭证"
            );
        }

        return authorization.substring(7);
    }

    private ResponseEntity<Map<String, String>> errorResponse(
            String message) {

        Map<String, String> result = new HashMap<>();
        result.put("message", message);

        return ResponseEntity.badRequest().body(result);
    }

    private Map<String, Object> success(String message, Object data) {

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", message);
        result.put("data", data);

        return result;
    }
}
