package com.campus.backend;

import com.campus.backend.controller.PointsController;
import com.campus.backend.dto.PointsAccountResponse;
import com.campus.backend.dto.PointsRecordPageResponse;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.service.PointsAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 积分只读接口权限测试（MockMvc，不连接数据库）。
 *
 * <p>验证未登录 401、伪造 userId 403、本人查询 200，以及响应结构。</p>
 */
class PointsControllerTest {

    private PointsAccountService pointsAccountService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        pointsAccountService = mock(PointsAccountService.class);

        mockMvc = MockMvcBuilders
                .standaloneSetup(new PointsController(pointsAccountService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldReturn401WhenAuthorizationMissing() throws Exception {

        mockMvc.perform(get("/points"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldReturn403WhenQueryingAnotherUser() throws Exception {

        when(pointsAccountService.getCurrentUserId("token")).thenReturn(1L);

        mockMvc.perform(get("/points")
                        .header("Authorization", "Bearer token")
                        .param("userId", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldReturnCurrentUserAccount() throws Exception {

        PointsAccountResponse response = new PointsAccountResponse();
        response.setUserId(1L);
        response.setBalance(120);
        response.setAvailablePoints(120);
        response.setNegative(false);

        when(pointsAccountService.getAccount("token")).thenReturn(response);

        mockMvc.perform(get("/points")
                        .header("Authorization", "Bearer token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.balance").value(120))
                .andExpect(jsonPath("$.data.availablePoints").value(120));
    }

    @Test
    void shouldReturnCurrentUserRecords() throws Exception {

        PointsRecordPageResponse response = new PointsRecordPageResponse();
        response.setList(List.of());
        response.setTotal(0);
        response.setPage(1);
        response.setSize(10);
        response.setTotalPages(0);

        when(pointsAccountService.getRecords("token", 1, 10))
                .thenReturn(response);

        mockMvc.perform(get("/points/records")
                        .header("Authorization", "Bearer token")
                        .param("page", "1")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.list").isArray());
    }
}
