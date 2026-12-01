package com.campus.backend;

import com.campus.backend.controller.AdminPlatformWalletController;
import com.campus.backend.dto.PlatformFeeRecordResponse;
import com.campus.backend.dto.PlatformFlowResponse;
import com.campus.backend.dto.PlatformWalletSummaryResponse;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.service.AdminPlatformWalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员平台钱包接口测试：只验证权限与响应结构，不连接数据库、不产生任何写入。
 */
class AdminPlatformWalletControllerTest {

    private AdminPlatformWalletService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        service = mock(AdminPlatformWalletService.class);

        mockMvc = MockMvcBuilders
                .standaloneSetup(new AdminPlatformWalletController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldReturnWalletSummaryForAdmin() throws Exception {

        PlatformWalletSummaryResponse summary = new PlatformWalletSummaryResponse();
        summary.setAccountId(1L);
        summary.setAccountName("平台账户");
        summary.setBalance(new BigDecimal("123.45"));
        summary.setTotalFeeIncome(new BigDecimal("6.78"));
        summary.setMonthFeeIncome(new BigDecimal("2.00"));
        summary.setTodayFeeIncome(new BigDecimal("1.00"));
        summary.setUpdatedAt(LocalDateTime.of(2026, 11, 28, 10, 0));

        when(service.getSummary("Bearer admin-token")).thenReturn(summary);

        mockMvc.perform(get("/admin/platform/wallet")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accountId").value(1))
                .andExpect(jsonPath("$.data.balance").value(123.45))
                .andExpect(jsonPath("$.data.totalFeeIncome").value(6.78))
                .andExpect(jsonPath("$.data.monthFeeIncome").value(2.00))
                .andExpect(jsonPath("$.data.todayFeeIncome").value(1.00));
    }

    @Test
    void shouldReturnFeeRecordsForAdmin() throws Exception {

        PlatformFeeRecordResponse record = new PlatformFeeRecordResponse();
        record.setSettlementRecordId(9L);
        record.setOrderId(5L);
        record.setOrderNo("ORDER-1");
        record.setSubOrderNo("SUB-1");
        record.setFeeRate(new BigDecimal("0.0050"));
        record.setFeeAmount(new BigDecimal("0.50"));

        Map<String, Object> page = new LinkedHashMap<>();
        page.put("list", List.of(record));
        page.put("total", 1L);
        page.put("page", 1);
        page.put("size", 10);
        page.put("totalPages", 1);

        when(service.listFeeRecords("Bearer admin-token", 1, 10)).thenReturn(page);

        mockMvc.perform(get("/admin/platform/fee-records")
                        .param("page", "1")
                        .param("size", "10")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].orderNo").value("ORDER-1"))
                .andExpect(jsonPath("$.data.list[0].feeAmount").value(0.50));
    }

    @Test
    void shouldReturnFlowsForAdmin() throws Exception {

        PlatformFlowResponse flow = new PlatformFlowResponse();
        flow.setId(1L);
        flow.setOrderId(5L);
        flow.setOrderNo("ORDER-1");
        flow.setAmount(new BigDecimal("-99.50"));
        flow.setRecordType("MERCHANT_SETTLEMENT");
        flow.setBalanceBefore(new BigDecimal("200.00"));
        flow.setBalanceAfter(new BigDecimal("100.50"));

        Map<String, Object> page = new LinkedHashMap<>();
        page.put("list", List.of(flow));
        page.put("total", 1L);
        page.put("page", 1);
        page.put("size", 10);
        page.put("totalPages", 1);

        when(service.listFlows("Bearer admin-token", 1, 10)).thenReturn(page);

        mockMvc.perform(get("/admin/platform/flows")
                        .param("page", "1")
                        .param("size", "10")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].recordType").value("MERCHANT_SETTLEMENT"))
                .andExpect(jsonPath("$.data.list[0].orderNo").value("ORDER-1"));
    }

    @Test
    void shouldRejectNonAdmin() throws Exception {

        when(service.getSummary(anyString()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        mockMvc.perform(get("/admin/platform/wallet")
                        .header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("没有管理员权限"));

        verify(service, never()).listFeeRecords(any(), anyInt(), anyInt());
        verify(service, never()).listFlows(any(), anyInt(), anyInt());
    }

    @Test
    void shouldRejectMissingToken() throws Exception {

        when(service.getSummary(any()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        mockMvc.perform(get("/admin/platform/wallet"))
                .andExpect(status().isForbidden());
    }
}
