package com.campus.backend;

import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PointsAccountService;
import com.campus.backend.service.PointsGrantService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 积分发放单元测试（Mockito）。
 *
 * <p>仅验证规则分支、金额取整、调用约束与事务内顺序，不代表真实 MySQL
 * 行锁、并发互斥或事务回滚验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class PointsGrantServiceTest {

    private static final Long ORDER_ITEM_ID = 1L;
    private static final Long MERCHANT_ORDER_ID = 2L;
    private static final Long ORDER_ID = 3L;
    private static final Long BUYER_USER_ID = 9L;

    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private MerchantOrderMapper merchantOrderMapper;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private ReturnRequestMapper returnRequestMapper;
    @Mock
    private PointsAccountService pointsAccountService;
    @Mock
    private OrderService orderService;

    private PointsGrantService pointsGrantService;

    @BeforeEach
    void setUp() {

        pointsGrantService = new PointsGrantService(
                orderItemMapper,
                merchantOrderMapper,
                orderMapper,
                returnRequestMapper,
                pointsAccountService,
                orderService
        );

        lenient().when(orderService.getMigrationState())
                .thenReturn(OrderService.MigrationState.READY);
    }

    @Test
    void shouldNotGrantBeforeTwentyFourHours() {

        stubItem("10.99", "0.00", "10.99", LocalDateTime.now().minusHours(23));

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper, never()).markGranted(anyLong(), anyInt(), any());
        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldGrantJustAfterTwentyFourHoursBoundary() {

        stubItem("10.99", "0.00", "10.99",
                LocalDateTime.now().minusHours(24).minusSeconds(1));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(10), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper).markGranted(eq(ORDER_ITEM_ID), eq(10), any());
        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(10), eq("ORDER_POINTS_GRANT"),
                eq("POINTS-GRANT-1"), any(), eq(ORDER_ID), eq(ORDER_ITEM_ID),
                eq("ORDER_GRANT"));
    }

    @Test
    void shouldNotGrantExactlyAtTwentyFourHoursDeadline() {

        LocalDateTime completedAt = LocalDateTime.now().minusHours(24);
        stubItem("10.00", "0.00", "10.00", completedAt);

        PointsGrantService fixedClockService = serviceAt(completedAt.plusHours(24));

        assertFalse(fixedClockService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper, never()).markGranted(anyLong(), anyInt(), any());
        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldGrantOneSecondAfterTwentyFourHoursDeadline() {

        LocalDateTime completedAt = LocalDateTime.now().minusHours(24).minusSeconds(1);
        stubItem("10.00", "0.00", "10.00", completedAt);
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(10), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        PointsGrantService fixedClockService =
                serviceAt(completedAt.plusHours(24).plusSeconds(1));

        assertTrue(fixedClockService.grantPointsForItem(ORDER_ITEM_ID));

        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(10), any(), eq("POINTS-GRANT-1"),
                any(), eq(ORDER_ID), eq(ORDER_ITEM_ID), any());
    }

    @Test
    void shouldGrantAfterTwentyFourHoursWithoutReturnRequest() {

        stubItem("100.00", "20.00", "80.00", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(80), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(80), any(), eq("POINTS-GRANT-1"),
                any(), eq(ORDER_ID), eq(ORDER_ITEM_ID), eq("ORDER_GRANT"));
    }

    @Test
    void shouldSkipWhenPendingReturnRequestExists() {

        stubItem("50.00", "0.00", "50.00", LocalDateTime.now().minusHours(30));
        when(returnRequestMapper.selectBlockingIdsForUpdate(ORDER_ITEM_ID))
                .thenReturn(Collections.singletonList(500L));

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper, never()).markGranted(anyLong(), anyInt(), any());
        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldGrantAfterReturnRequestRejected() {

        stubItem("50.00", "0.00", "50.00", LocalDateTime.now().minusHours(30));
        // REJECTED 不在阻塞查询结果内
        when(returnRequestMapper.selectBlockingIdsForUpdate(ORDER_ITEM_ID))
                .thenReturn(Collections.emptyList());
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(50), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(pointsAccountService, times(1)).addPoints(
                eq(BUYER_USER_ID), eq(50), any(), any(), any(),
                eq(ORDER_ID), eq(ORDER_ITEM_ID), any());
    }

    @Test
    void shouldSkipWhenReturnRequestApproved() {

        stubItem("50.00", "0.00", "50.00", LocalDateTime.now().minusHours(30));
        when(returnRequestMapper.selectBlockingIdsForUpdate(ORDER_ITEM_ID))
                .thenReturn(Collections.singletonList(501L));

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldJudgeEachMerchantOrderIndependently() {

        stubItem("10.00", "0.00", "10.00", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(10), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        // 另一个子订单未满 24 小时
        Long secondItemId = 11L;
        OrderItem secondItem = item("20.00", "0.00", "20.00");
        secondItem.setId(secondItemId);
        secondItem.setMerchantOrderId(12L);
        when(orderItemMapper.selectByIdWithPointsForUpdate(secondItemId))
                .thenReturn(secondItem);

        MerchantOrder secondMerchantOrder = merchantOrder(
                LocalDateTime.now().minusHours(10));
        secondMerchantOrder.setId(12L);
        when(merchantOrderMapper.selectById(12L)).thenReturn(secondMerchantOrder);

        assertFalse(pointsGrantService.grantPointsForItem(secondItemId));

        verify(orderItemMapper, never()).markGranted(eq(secondItemId), anyInt(), any());
    }

    @Test
    void shouldJudgeEachItemIndependentlyWithinSameMerchantOrder() {

        stubItem("10.00", "0.00", "10.00", LocalDateTime.now().minusHours(30));
        when(returnRequestMapper.selectBlockingIdsForUpdate(ORDER_ITEM_ID))
                .thenReturn(Collections.singletonList(500L));

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        Long secondItemId = 21L;
        OrderItem secondItem = item("30.00", "0.00", "30.00");
        secondItem.setId(secondItemId);
        when(orderItemMapper.selectByIdWithPointsForUpdate(secondItemId))
                .thenReturn(secondItem);
        when(returnRequestMapper.selectBlockingIdsForUpdate(secondItemId))
                .thenReturn(Collections.emptyList());
        when(orderItemMapper.markGranted(eq(secondItemId), eq(30), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(secondItemId));

        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(30), any(), eq("POINTS-GRANT-21"),
                any(), eq(ORDER_ID), eq(secondItemId), any());
    }

    @Test
    void shouldFloorCashAmountToPoints() {

        assertEquals(10, pointsGrantService.calculateGrantedPoints(new BigDecimal("10.99")));
        assertEquals(0, pointsGrantService.calculateGrantedPoints(new BigDecimal("0.99")));
        assertEquals(100, pointsGrantService.calculateGrantedPoints(new BigDecimal("100.00")));
        assertEquals(0, pointsGrantService.calculateGrantedPoints(BigDecimal.ZERO));
    }

    @Test
    void shouldNotGrantPointsForDiscountPart() {

        stubItem("100.00", "30.00", "70.00", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(70), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(70), any(), any(), any(),
                eq(ORDER_ID), eq(ORDER_ITEM_ID), any());
    }

    @Test
    void shouldMarkGrantedWithoutRecordWhenCashBelowOneYuan() {

        stubItem("0.99", "0.00", "0.99", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(0), any()))
                .thenReturn(1);

        assertTrue(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper).markGranted(eq(ORDER_ITEM_ID), eq(0), any());
        verifyNoInteractions(pointsAccountService);
        verifyNoInteractions(orderMapper);
    }

    @Test
    void shouldNotGrantTwiceWhenItemAlreadyGranted() {

        OrderItem orderItem = item("10.00", "0.00", "10.00");
        orderItem.setPointsGrantStatus("GRANTED");
        when(orderItemMapper.selectByIdWithPointsForUpdate(ORDER_ITEM_ID))
                .thenReturn(orderItem);

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper, never()).markGranted(anyLong(), anyInt(), any());
        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldNotGrantWhenConditionalUpdateLosesRace() {

        stubItem("10.00", "0.00", "10.00", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(10), any()))
                .thenReturn(0);

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldPropagateAccountFailureSoTransactionRollsBack() {

        stubItem("10.00", "0.00", "10.00", LocalDateTime.now().minusHours(30));
        when(orderItemMapper.markGranted(eq(ORDER_ITEM_ID), eq(10), any()))
                .thenReturn(1);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order());
        when(pointsAccountService.addPoints(
                anyLong(), anyInt(), any(), any(), any(), anyLong(), anyLong(), any()))
                .thenThrow(new BusinessException("积分账户更新失败"));

        assertThrows(BusinessException.class,
                () -> pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        // 状态先经条件更新，异常向上抛出由 Spring 事务回滚（单元测试无法验证回滚本身）
        verify(orderItemMapper).markGranted(eq(ORDER_ITEM_ID), eq(10), any());
    }

    @Test
    void shouldFailWhenCashSnapshotMissing() {

        stubItem(null, "10.00", null, LocalDateTime.now().minusHours(30));

        assertThrows(BusinessException.class,
                () -> pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verify(orderItemMapper, never()).markGranted(anyLong(), anyInt(), any());
        verifyNoInteractions(pointsAccountService);
    }

    @Test
    void shouldSkipAllStatesWhenMigrationNotReady() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.LEGACY);

        assertFalse(pointsGrantService.grantPointsForItem(ORDER_ITEM_ID));

        verifyNoInteractions(orderItemMapper, merchantOrderMapper, orderMapper,
                returnRequestMapper, pointsAccountService);
    }

    private PointsGrantService serviceAt(LocalDateTime now) {

        ZoneId zone = ZoneId.systemDefault();

        return new PointsGrantService(
                orderItemMapper,
                merchantOrderMapper,
                orderMapper,
                returnRequestMapper,
                pointsAccountService,
                orderService,
                Clock.fixed(now.atZone(zone).toInstant(), zone));
    }

    private void stubItem(
            String amount,
            String discount,
            String cash,
            LocalDateTime completedAt) {

        OrderItem orderItem = item(amount, discount, cash);
        when(orderItemMapper.selectByIdWithPointsForUpdate(ORDER_ITEM_ID))
                .thenReturn(orderItem);

        lenient().when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder(completedAt));
        lenient().when(returnRequestMapper.selectBlockingIdsForUpdate(ORDER_ITEM_ID))
                .thenReturn(Collections.emptyList());
    }

    private OrderItem item(String amount, String discount, String cash) {

        OrderItem orderItem = new OrderItem();
        orderItem.setId(ORDER_ITEM_ID);
        orderItem.setMerchantOrderId(MERCHANT_ORDER_ID);
        orderItem.setPointsGrantStatus("NONE");
        orderItem.setPrice(amount == null ? null : new BigDecimal(amount));
        orderItem.setQuantity(1);
        orderItem.setAmount(amount == null ? null : new BigDecimal(amount));
        orderItem.setPointsDiscountAmount(discount == null ? null : new BigDecimal(discount));
        orderItem.setCashPayAmount(cash == null ? null : new BigDecimal(cash));

        return orderItem;
    }

    private MerchantOrder merchantOrder(LocalDateTime completedAt) {

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setId(MERCHANT_ORDER_ID);
        merchantOrder.setOrderId(ORDER_ID);
        merchantOrder.setSubOrderNo("MO202611260001");
        merchantOrder.setStatus("COMPLETED");
        merchantOrder.setCompletedAt(completedAt);

        return merchantOrder;
    }

    private Order order() {

        Order order = new Order();
        order.setId(ORDER_ID);
        order.setUserId(BUYER_USER_ID);

        return order;
    }
}
