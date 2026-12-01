package com.campus.backend;

import com.campus.backend.dto.PlatformFeeRecordResponse;
import com.campus.backend.dto.PlatformFlowResponse;
import com.campus.backend.dto.PlatformWalletSummaryResponse;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.service.AdminPlatformWalletService;
import com.campus.backend.service.AdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 平台钱包口径测试：余额只读账户，手续费只读结算快照，且不产生任何写操作。
 */
class AdminPlatformWalletServiceTest {

    private AdminService adminService;
    private PlatformAccountMapper platformAccountMapper;
    private SettlementRecordMapper settlementRecordMapper;
    private PlatformFlowMapper platformFlowMapper;

    private AdminPlatformWalletService service;

    @BeforeEach
    void setUp() {

        adminService = mock(AdminService.class);
        platformAccountMapper = mock(PlatformAccountMapper.class);
        settlementRecordMapper = mock(SettlementRecordMapper.class);
        platformFlowMapper = mock(PlatformFlowMapper.class);

        service = new AdminPlatformWalletService(
                adminService,
                platformAccountMapper,
                settlementRecordMapper,
                platformFlowMapper
        );
    }

    @Test
    void shouldReadBalanceAndFeeIncomeWithoutAnyWrite() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        PlatformAccount account = new PlatformAccount();
        account.setId(1L);
        account.setAccountName("平台账户");
        account.setBalance(new BigDecimal("500.00"));
        account.setUpdatedAt(LocalDateTime.of(2026, 11, 28, 9, 0));

        when(platformAccountMapper.selectById(1L)).thenReturn(account);
        when(settlementRecordMapper.sumSettledFeeIncome())
                .thenReturn(new BigDecimal("12.34"));
        when(settlementRecordMapper.sumSettledFeeIncomeSince(any(LocalDateTime.class)))
                .thenReturn(new BigDecimal("5.00"), new BigDecimal("1.00"));

        PlatformWalletSummaryResponse summary =
                service.getSummary("Bearer admin-token");

        assertEquals(1L, summary.getAccountId());
        assertEquals(new BigDecimal("500.00"), summary.getBalance());
        assertEquals(new BigDecimal("12.34"), summary.getTotalFeeIncome());
        assertEquals(new BigDecimal("5.00"), summary.getMonthFeeIncome());
        assertEquals(new BigDecimal("1.00"), summary.getTodayFeeIncome());

        verify(platformAccountMapper).selectById(1L);
        verifyNoMoreInteractions(platformAccountMapper);

        verify(platformFlowMapper, never()).insert(any(PlatformFlow.class));
        verify(settlementRecordMapper, never()).insert(any(SettlementRecord.class));
        verify(platformAccountMapper, never()).addBalance(anyLong(), any());
        verify(platformAccountMapper, never()).updateById(any(PlatformAccount.class));
    }

    @Test
    void shouldPageFeeRecords() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        PlatformFeeRecordResponse record = new PlatformFeeRecordResponse();
        record.setSettlementRecordId(3L);
        record.setOrderNo("ORDER-3");
        record.setFeeAmount(new BigDecimal("0.30"));

        when(settlementRecordMapper.countFeeRecords()).thenReturn(11L);
        when(settlementRecordMapper.selectFeeRecords(10L, 10))
                .thenReturn(List.of(record));

        Map<String, Object> data =
                service.listFeeRecords("Bearer admin-token", 2, 10);

        assertEquals(11L, data.get("total"));
        assertEquals(2, data.get("page"));
        assertEquals(2L, data.get("totalPages"));
        assertEquals(List.of(record), data.get("list"));

        verify(settlementRecordMapper, never()).insert(any(SettlementRecord.class));
        verify(platformFlowMapper, never()).insert(any(PlatformFlow.class));
    }

    @Test
    void shouldPagePlatformFlows() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        PlatformFlowResponse flow = new PlatformFlowResponse();
        flow.setId(8L);
        flow.setRecordType("MERCHANT_SETTLEMENT");
        flow.setAmount(new BigDecimal("-59.70"));

        when(platformFlowMapper.countAdminFlows()).thenReturn(1L);
        when(platformFlowMapper.selectAdminFlows(0L, 10))
                .thenReturn(List.of(flow));

        Map<String, Object> data =
                service.listFlows("Bearer admin-token", 1, 10);

        assertEquals(1L, data.get("total"));
        assertEquals(List.of(flow), data.get("list"));

        verify(platformFlowMapper, never()).insert(any(PlatformFlow.class));
        verify(settlementRecordMapper, never()).insert(any(SettlementRecord.class));
    }

    @Test
    void shouldRejectNonAdmin() {

        when(adminService.requireAdmin(any()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        assertThrows(
                ForbiddenException.class,
                () -> service.getSummary("Bearer user-token")
        );

        verify(platformAccountMapper, never()).selectById(anyLong());
    }

    @Test
    void shouldFailWhenPlatformAccountMissing() {

        when(adminService.requireAdmin(any())).thenReturn(new User());
        when(platformAccountMapper.selectById(1L)).thenReturn(null);

        assertThrows(
                NotFoundException.class,
                () -> service.getSummary("Bearer admin-token")
        );
    }
}
