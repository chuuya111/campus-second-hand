package com.campus.backend.service;

import com.campus.backend.dto.PlatformFeeRecordResponse;
import com.campus.backend.dto.PlatformFlowResponse;
import com.campus.backend.dto.PlatformWalletSummaryResponse;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理员平台钱包查询服务（只读）。
 *
 * <p>平台余额只读取 platform_account，手续费收入只统计 settlement_record 结算快照，
 * 本服务不写任何流水、不改任何余额，避免手续费重复入账。</p>
 */
@Service
public class AdminPlatformWalletService {

    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final AdminService adminService;
    private final PlatformAccountMapper platformAccountMapper;
    private final SettlementRecordMapper settlementRecordMapper;
    private final PlatformFlowMapper platformFlowMapper;

    public AdminPlatformWalletService(
            AdminService adminService,
            PlatformAccountMapper platformAccountMapper,
            SettlementRecordMapper settlementRecordMapper,
            PlatformFlowMapper platformFlowMapper) {

        this.adminService = adminService;
        this.platformAccountMapper = platformAccountMapper;
        this.settlementRecordMapper = settlementRecordMapper;
        this.platformFlowMapper = platformFlowMapper;
    }

    /**
     * 平台钱包汇总：余额直接取账户，手续费收入取结算快照。
     */
    public PlatformWalletSummaryResponse getSummary(String authorization) {

        adminService.requireAdmin(authorization);

        PlatformAccount account =
                platformAccountMapper.selectById(PLATFORM_ACCOUNT_ID);

        if (account == null) {
            throw new NotFoundException("平台账户不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime monthStart = todayStart.withDayOfMonth(1);

        PlatformWalletSummaryResponse response =
                new PlatformWalletSummaryResponse();

        response.setAccountId(account.getId());
        response.setAccountName(account.getAccountName());
        response.setBalance(zeroIfNull(account.getBalance()));
        response.setUpdatedAt(account.getUpdatedAt());

        BigDecimal totalFee = settlementRecordMapper.sumSettledFeeIncome();
        BigDecimal monthFee =
                settlementRecordMapper.sumSettledFeeIncomeSince(monthStart);
        BigDecimal todayFee =
                settlementRecordMapper.sumSettledFeeIncomeSince(todayStart);

        response.setTotalFeeIncome(zeroIfNull(totalFee));
        response.setMonthFeeIncome(zeroIfNull(monthFee));
        response.setTodayFeeIncome(zeroIfNull(todayFee));

        return response;
    }

    /**
     * 手续费明细分页。
     */
    public Map<String, Object> listFeeRecords(
            String authorization, Integer page, Integer size) {

        adminService.requireAdmin(authorization);

        int currentPage = normalizePage(page);
        int pageSize = normalizeSize(size);
        long offset = (long) (currentPage - 1) * pageSize;

        long total = settlementRecordMapper.countFeeRecords();
        List<PlatformFeeRecordResponse> list =
                settlementRecordMapper.selectFeeRecords(offset, pageSize);

        return pageResult(list, total, currentPage, pageSize);
    }

    /**
     * 平台资金流水分页。
     */
    public Map<String, Object> listFlows(
            String authorization, Integer page, Integer size) {

        adminService.requireAdmin(authorization);

        int currentPage = normalizePage(page);
        int pageSize = normalizeSize(size);
        long offset = (long) (currentPage - 1) * pageSize;

        long total = platformFlowMapper.countAdminFlows();
        List<PlatformFlowResponse> list =
                platformFlowMapper.selectAdminFlows(offset, pageSize);

        return pageResult(list, total, currentPage, pageSize);
    }

    private Map<String, Object> pageResult(
            List<?> list, long total, int page, int size) {

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("list", list);
        data.put("total", total);
        data.put("page", page);
        data.put("size", size);
        data.put("totalPages", size <= 0 ? 0 : (total + size - 1) / size);

        return data;
    }

    private int normalizePage(Integer page) {

        return page == null || page < 1 ? 1 : page;
    }

    private int normalizeSize(Integer size) {

        if (size == null || size < 1) {
            return DEFAULT_PAGE_SIZE;
        }

        return Math.min(size, MAX_PAGE_SIZE);
    }

    private BigDecimal zeroIfNull(BigDecimal value) {

        return value == null ? BigDecimal.ZERO : value;
    }
}
