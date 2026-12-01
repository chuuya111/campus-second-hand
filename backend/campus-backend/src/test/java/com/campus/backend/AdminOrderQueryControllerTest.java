package com.campus.backend;

import com.campus.backend.controller.AdminOrderController;
import com.campus.backend.dto.AdminOrderDetailResponse;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.service.AdminOrderQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理员平台订单接口测试：只验证权限与响应结构，不连接数据库。
 */
class AdminOrderQueryControllerTest {

    private AdminOrderQueryService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        service = mock(AdminOrderQueryService.class);

        mockMvc = MockMvcBuilders
                .standaloneSetup(new AdminOrderController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldReturnOrderListForAdmin() throws Exception {

        Map<String, Object> page = new LinkedHashMap<>();
        page.put("list", List.of());
        page.put("total", 0L);
        page.put("page", 1);
        page.put("size", 10);
        page.put("totalPages", 0);

        when(service.listOrders("Bearer admin-token", "ORDER", "PAID", 1, 10))
                .thenReturn(page);

        mockMvc.perform(get("/admin/orders")
                        .param("keyword", "ORDER")
                        .param("status", "PAID")
                        .param("page", "1")
                        .param("size", "10")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void shouldReturnOrderDetailForAdmin() throws Exception {

        AdminOrderDetailResponse detail = new AdminOrderDetailResponse();
        detail.setOrderId(10L);
        detail.setOrderNo("ORDER-10");
        detail.setTotalAmount(new BigDecimal("100.00"));

        AdminOrderDetailResponse.AdminSubOrderResponse subOrder =
                new AdminOrderDetailResponse.AdminSubOrderResponse();
        subOrder.setMerchantOrderId(20L);
        subOrder.setSubOrderNo("SUB-20");
        subOrder.setTotalFeeAmount(new BigDecimal("0.10"));
        subOrder.setSettlementStatus("SETTLED");
        detail.setSubOrders(List.of(subOrder));

        when(service.getOrderDetail("Bearer admin-token", 10L)).thenReturn(detail);

        mockMvc.perform(get("/admin/orders/10")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value("ORDER-10"))
                .andExpect(jsonPath("$.data.subOrders[0].subOrderNo").value("SUB-20"))
                .andExpect(jsonPath("$.data.subOrders[0].settlementStatus").value("SETTLED"));
    }

    @Test
    void shouldReturnNotFoundForMissingOrder() throws Exception {

        when(service.getOrderDetail(anyString(), eq(99L)))
                .thenThrow(new NotFoundException("订单不存在"));

        mockMvc.perform(get("/admin/orders/99")
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("订单不存在"));
    }

    @Test
    void shouldRejectNonAdmin() throws Exception {

        when(service.listOrders(anyString(), any(), any(), any(), any()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        mockMvc.perform(get("/admin/orders")
                        .header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));

        verify(service, never()).getOrderDetail(anyString(), any());
    }

    @Test
    void shouldRejectMissingToken() throws Exception {

        when(service.listOrders(any(), any(), any(), any(), any()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        mockMvc.perform(get("/admin/orders"))
                .andExpect(status().isForbidden());
    }
}
