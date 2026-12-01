package com.campus.backend.controller;

import com.campus.backend.service.AdminPlatformWalletService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员平台钱包查询接口（只读）。
 */
@RestController
@RequestMapping("/admin/platform")
public class AdminPlatformWalletController {

    private final AdminPlatformWalletService adminPlatformWalletService;

    public AdminPlatformWalletController(
            AdminPlatformWalletService adminPlatformWalletService) {

        this.adminPlatformWalletService = adminPlatformWalletService;
    }

    /**
     * 平台钱包汇总：余额、累计/本月/今日手续费收入。
     */
    @GetMapping("/wallet")
    public Map<String, Object> getWallet(
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        return success(
                "查询成功",
                adminPlatformWalletService.getSummary(authorization)
        );
    }

    /**
     * 平台手续费明细分页。
     */
    @GetMapping("/fee-records")
    public Map<String, Object> listFeeRecords(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询成功",
                adminPlatformWalletService.listFeeRecords(
                        authorization, page, size)
        );
    }

    /**
     * 平台资金流水分页。
     */
    @GetMapping("/flows")
    public Map<String, Object> listFlows(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询成功",
                adminPlatformWalletService.listFlows(
                        authorization, page, size)
        );
    }

    private Map<String, Object> success(String message, Object data) {

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", message);
        result.put("data", data);

        return result;
    }
}
