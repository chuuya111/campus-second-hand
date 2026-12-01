package com.campus.backend.controller;

import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.dto.ReturnRequestResponse;
import com.campus.backend.service.ReturnService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 退货申请与商家审核接口。
 */
@RestController
@RequestMapping("/returns")
public class ReturnController {

    private final ReturnService returnService;

    public ReturnController(ReturnService returnService) {
        this.returnService = returnService;
    }

    /**
     * 买家为某个订单明细申请退货（后端强制校验 24 小时期限）。
     */
    @PostMapping
    public Map<String, Object> apply(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @Valid @RequestBody ReturnApplyRequest request) {

        ReturnRequestResponse data = returnService.apply(
                authorization,
                request
        );

        return success("退货申请已提交，等待商家审核", data);
    }

    /**
     * 商家审核退货申请。
     */
    @PutMapping("/{id}/audit")
    public Map<String, Object> audit(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @PathVariable Long id,
            @Valid @RequestBody ReturnAuditRequest request) {

        ReturnRequestResponse data = returnService.audit(
                authorization,
                id,
                request
        );

        return success(
                "APPROVED".equals(request.getDecision())
                        ? "退货申请已通过，退款已完成"
                        : "退货申请已拒绝",
                data
        );
    }

    /**
     * 买家查看自己的退货申请。
     */
    @GetMapping("/my")
    public Map<String, Object> myReturns(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询退货申请成功",
                returnService.getMyReturns(authorization, page, size)
        );
    }

    /**
     * 商家查看本店铺的退货申请。
     */
    @GetMapping("/merchant")
    public Map<String, Object> merchantReturns(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {

        return success(
                "查询店铺退货申请成功",
                returnService.getMerchantReturns(
                        authorization,
                        status,
                        page,
                        size
                )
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
