package com.campus.backend;

import com.campus.backend.dto.ReceiptConfirmResponse;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.service.MerchantOrderService;
import com.campus.backend.task.AutoConfirmScheduler;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自动确认收货定时任务游标分页与异常隔离单元测试。
 *
 * <p>验证单条失败不影响后续订单、失败订单不会被同一轮重复扫描、
 * 单次扫描量有上限且下一次任务仍会重试失败订单。
 * 本测试不连接数据库，不涉及资金写操作。</p>
 */
class AutoConfirmSchedulerTest {

    private static final int BATCH_SIZE = 200;
    private static final int MAX_PER_RUN = 2000;

    private MerchantOrderMapper mockMapper() {
        return mock(MerchantOrderMapper.class);
    }

    private MerchantOrderService mockService() {
        return mock(MerchantOrderService.class);
    }

    @Test
    void shouldContinueWhenSingleOrderFails() {

        MerchantOrderMapper merchantOrderMapper = mockMapper();
        MerchantOrderService merchantOrderService = mockService();

        when(merchantOrderMapper.selectAutoConfirmCandidateIds(
                any(LocalDateTime.class), anyLong(), anyInt()))
                .thenReturn(List.of(11L, 12L, 13L));

        when(merchantOrderService.autoConfirmReceipt(11L))
                .thenReturn(new ReceiptConfirmResponse());

        when(merchantOrderService.autoConfirmReceipt(12L))
                .thenThrow(new IllegalStateException("模拟单个订单结算失败"));

        when(merchantOrderService.autoConfirmReceipt(13L))
                .thenReturn(new ReceiptConfirmResponse());

        AutoConfirmScheduler scheduler = new AutoConfirmScheduler(
                merchantOrderMapper, merchantOrderService,
                BATCH_SIZE, MAX_PER_RUN);

        assertDoesNotThrow(scheduler::autoConfirmExpiredMerchantOrders);

        verify(merchantOrderService, times(1)).autoConfirmReceipt(11L);
        verify(merchantOrderService, times(1)).autoConfirmReceipt(12L);
        verify(merchantOrderService, times(1)).autoConfirmReceipt(13L);
    }

    /**
     * 第一页 200 条全部失败时，游标仍推进到第 200 条，
     * 后续更大 ID 的订单必须继续被处理。
     */
    @Test
    void shouldProcessLaterOrdersWhenFirstBatchAllFail() {

        MerchantOrderMapper merchantOrderMapper = mockMapper();
        MerchantOrderService merchantOrderService = mockService();

        List<Long> firstBatch = LongStream.rangeClosed(1, 200)
                .boxed()
                .toList();

        when(merchantOrderMapper.selectAutoConfirmCandidateIds(
                any(LocalDateTime.class), eq(0L), eq(200)))
                .thenReturn(firstBatch);

        when(merchantOrderMapper.selectAutoConfirmCandidateIds(
                any(LocalDateTime.class), eq(200L), anyInt()))
                .thenReturn(List.of(201L, 202L));

        when(merchantOrderService.autoConfirmReceipt(anyLong()))
                .thenThrow(new IllegalStateException("模拟前 200 条持续失败"));

        // 已有 anyLong() 的抛异常桩，重新设置具体订单需使用 doReturn
        doReturn(new ReceiptConfirmResponse())
                .when(merchantOrderService).autoConfirmReceipt(201L);

        doReturn(new ReceiptConfirmResponse())
                .when(merchantOrderService).autoConfirmReceipt(202L);

        AutoConfirmScheduler scheduler = new AutoConfirmScheduler(
                merchantOrderMapper, merchantOrderService,
                BATCH_SIZE, MAX_PER_RUN);

        assertDoesNotThrow(scheduler::autoConfirmExpiredMerchantOrders);

        verify(merchantOrderMapper, times(1))
                .selectAutoConfirmCandidateIds(any(LocalDateTime.class),
                        eq(200L), anyInt());
        verify(merchantOrderService, times(1)).autoConfirmReceipt(201L);
        verify(merchantOrderService, times(1)).autoConfirmReceipt(202L);
    }

    /**
     * 候选数据永远返回整页时，任务必须在达到单次最大扫描量后停止，
     * 不能无限循环。
     */
    @Test
    void shouldStopAtMaxPerRunWithoutInfiniteLoop() {

        MerchantOrderMapper merchantOrderMapper = mockMapper();
        MerchantOrderService merchantOrderService = mockService();

        when(merchantOrderMapper.selectAutoConfirmCandidateIds(
                any(LocalDateTime.class), anyLong(), anyInt()))
                .thenAnswer(invocation -> {
                    long afterId = invocation.getArgument(1);
                    int limit = invocation.getArgument(2);
                    return LongStream.rangeClosed(
                                    afterId + 1, afterId + limit)
                            .boxed()
                            .toList();
                });

        when(merchantOrderService.autoConfirmReceipt(anyLong()))
                .thenThrow(new IllegalStateException("模拟持续失败"));

        // 每页 2 条、单次最多 5 条：预期 3 次查询、5 次处理后停止
        AutoConfirmScheduler scheduler = new AutoConfirmScheduler(
                merchantOrderMapper, merchantOrderService, 2, 5);

        assertDoesNotThrow(scheduler::autoConfirmExpiredMerchantOrders);

        verify(merchantOrderMapper, times(3))
                .selectAutoConfirmCandidateIds(any(LocalDateTime.class),
                        anyLong(), anyInt());
        verify(merchantOrderService, times(5)).autoConfirmReceipt(anyLong());
    }

    /**
     * 本次失败的订单保留 PAID 后，下一次定时任务重新从游标 0 开始扫描，
     * 因而可以再次被选中并重试。
     */
    @Test
    void shouldRetryFailedOrderOnNextScheduledRun() {

        MerchantOrderMapper merchantOrderMapper = mockMapper();
        MerchantOrderService merchantOrderService = mockService();

        when(merchantOrderMapper.selectAutoConfirmCandidateIds(
                any(LocalDateTime.class), anyLong(), anyInt()))
                .thenReturn(List.of(11L));

        when(merchantOrderService.autoConfirmReceipt(11L))
                .thenThrow(new IllegalStateException("第一次执行失败"))
                .thenReturn(new ReceiptConfirmResponse());

        AutoConfirmScheduler scheduler = new AutoConfirmScheduler(
                merchantOrderMapper, merchantOrderService,
                BATCH_SIZE, MAX_PER_RUN);

        scheduler.autoConfirmExpiredMerchantOrders();
        scheduler.autoConfirmExpiredMerchantOrders();

        verify(merchantOrderMapper, times(2))
                .selectAutoConfirmCandidateIds(any(LocalDateTime.class),
                        anyLong(), anyInt());
        verify(merchantOrderService, times(2)).autoConfirmReceipt(11L);
    }
}
