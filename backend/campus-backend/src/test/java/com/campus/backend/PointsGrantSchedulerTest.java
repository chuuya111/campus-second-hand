package com.campus.backend;

import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PointsGrantService;
import com.campus.backend.task.PointsGrantScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 积分发放定时任务单元测试（Mockito）。
 *
 * <p>验证分页、计数与单条失败隔离；不代表真实并发或数据库锁验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class PointsGrantSchedulerTest {

    @Mock
    private PointsGrantService pointsGrantService;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private OrderService orderService;

    private PointsGrantScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new PointsGrantScheduler(pointsGrantService, orderItemMapper, orderService);
    }

    @Test
    void shouldCountAndIsolateFailuresWithinBatch() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(orderItemMapper.selectGrantCandidateIds(
                any(LocalDateTime.class), eq(0L), anyInt()))
                .thenReturn(Arrays.asList(1L, 2L, 3L));
        when(pointsGrantService.grantPointsForItem(1L)).thenReturn(true);
        when(pointsGrantService.grantPointsForItem(2L))
                .thenThrow(new IllegalStateException("模拟单条失败"));
        when(pointsGrantService.grantPointsForItem(3L)).thenReturn(false);

        PointsGrantScheduler.GrantRunSummary summary = scheduler.runOnce();

        assertEquals(3, summary.getScanned());
        assertEquals(1, summary.getGranted());
        assertEquals(1, summary.getSkipped());
        assertEquals(1, summary.getFailed());
        verify(pointsGrantService).grantPointsForItem(3L);
    }

    @Test
    void shouldDoNothingWhenMigrationNotReady() {

        when(orderService.getMigrationState())
                .thenReturn(OrderService.MigrationState.PARTIAL_OR_INVALID);

        PointsGrantScheduler.GrantRunSummary summary = scheduler.runOnce();

        assertEquals(0, summary.getScanned());
        verifyNoInteractions(orderItemMapper, pointsGrantService);
    }

    @Test
    void shouldStopWhenNoMoreCandidates() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(orderItemMapper.selectGrantCandidateIds(
                any(LocalDateTime.class), anyLong(), anyInt()))
                .thenReturn(Collections.emptyList());

        PointsGrantScheduler.GrantRunSummary summary = scheduler.runOnce();

        assertEquals(0, summary.getScanned());
    }
}
