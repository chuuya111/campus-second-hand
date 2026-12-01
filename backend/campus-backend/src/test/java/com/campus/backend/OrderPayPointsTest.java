package com.campus.backend;

import com.campus.backend.dto.OrderPayResponse;
import com.campus.backend.dto.PointsMigrationProbe;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PlatformReserveService;
import com.campus.backend.service.PointsAccountService;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 订单积分抵扣支付流程单元测试（Mockito，不连接数据库）。
 *
 * <p>覆盖积分抵扣校验、钱包按实付现金扣款、积分扣减、平台现金与 held 入账、
 * 明细准备金预留、订单状态条件更新、重复请求与失败传播。</p>
 *
 * <p><b>本测试不代表真实 MySQL 并发/行锁/事务回滚验证</b>；真实数据库验证
 * 必须在迁移获批后单独执行。涉及新列（points_used/cash_pay_amount 等）的 SQL
 * 在迁移执行前无法在真实库运行。</p>
 */
class OrderPayPointsTest {

    private static final String TOKEN = "test-token";

    private static final Long USER_ID = 100L;

    private static final Long ORDER_ID = 1L;

    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    private OrderMapper orderMapper;
    private MerchantOrderMapper merchantOrderMapper;
    private OrderItemMapper orderItemMapper;
    private ProductMapper productMapper;
    private UserMapper userMapper;
    private WalletRecordMapper walletRecordMapper;
    private PlatformAccountMapper platformAccountMapper;
    private PlatformFlowMapper platformFlowMapper;

    private JwtUtil jwtUtil;
    private PointsAccountService pointsAccountService;
    private PlatformReserveService platformReserveService;

    private com.campus.backend.service.WalletService walletService;

    private OrderService orderService;

    @BeforeEach
    void setUp() {

        orderMapper = mock(OrderMapper.class);
        merchantOrderMapper = mock(MerchantOrderMapper.class);
        orderItemMapper = mock(OrderItemMapper.class);
        productMapper = mock(ProductMapper.class);
        userMapper = mock(UserMapper.class);
        walletRecordMapper = mock(WalletRecordMapper.class);
        platformAccountMapper = mock(PlatformAccountMapper.class);
        platformFlowMapper = mock(PlatformFlowMapper.class);
        walletService = mock(com.campus.backend.service.WalletService.class);
        jwtUtil = mock(JwtUtil.class);
        pointsAccountService = mock(PointsAccountService.class);
        platformReserveService = mock(PlatformReserveService.class);

        orderService = new OrderService(
                orderMapper,
                merchantOrderMapper,
                orderItemMapper,
                mock(CartItemMapper.class),
                productMapper,
                mock(ProductImageMapper.class),
                mock(MerchantMapper.class),
                userMapper,
                walletRecordMapper,
                platformAccountMapper,
                platformFlowMapper,
                walletService,
                jwtUtil,
                pointsAccountService,
                platformReserveService
        );

        when(jwtUtil.getUserId(TOKEN)).thenReturn(USER_ID);

        User user = new User();
        user.setId(USER_ID);
        user.setStatus("ACTIVE");

        when(userMapper.selectById(USER_ID)).thenReturn(user);

        // 默认模拟“迁移完整（READY）”
        when(platformAccountMapper.probePointsMigration()).thenReturn(readyProbe());
    }

    @Test
    void shouldKeepLegacyPaymentWorkingWithoutPointsBeforeMigration() {

        // 完整旧结构：LEGACY
        when(platformAccountMapper.probePointsMigration()).thenReturn(legacyProbe());

        stubHappyPath("150.00");

        orderService.payOrder(TOKEN, ORDER_ID);

        verify(walletService).lockWallet(USER_ID);
        verify(walletService).deductBalance(5L, USER_ID, bd("150.00"));
        verify(platformAccountMapper).addBalance(PLATFORM_ACCOUNT_ID, bd("150.00"));
        verify(platformAccountMapper, never()).receivePayment(anyLong(), any());
        verify(orderMapper).payPendingOrder(eq(ORDER_ID), eq(USER_ID), any());
        verify(orderMapper, never()).payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any());
        verifyNoInteractions(pointsAccountService, platformReserveService);
        verify(orderItemMapper, never()).updatePointsAmounts(
                anyLong(), any(), any(), any());
    }

    @Test
    void shouldRejectAllPaymentsWhenMigrationPartiallyApplied() {

        // 只有 held_amount 存在，其余新增结构缺失 → PARTIAL_OR_INVALID
        when(platformAccountMapper.probePointsMigration()).thenReturn(partialProbe());

        BusinessException zeroPointException = assertThrows(BusinessException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 0));

        assertTrue(zeroPointException.getMessage().contains("迁移状态异常"));

        BusinessException pointsException = assertThrows(BusinessException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(pointsException.getMessage().contains("迁移状态异常"));

        verifyNoInteractions(orderMapper, walletService, pointsAccountService,
                platformReserveService, productMapper, walletRecordMapper,
                platformFlowMapper, merchantOrderMapper, orderItemMapper);
        verify(platformAccountMapper, never()).selectByIdForUpdate(anyLong());
        verify(platformAccountMapper, never()).addBalance(anyLong(), any());
        verify(platformAccountMapper, never()).receivePayment(anyLong(), any());
    }

    @Test
    void shouldRejectPaymentsWhenMigrationProbeFails() {

        when(platformAccountMapper.probePointsMigration())
                .thenThrow(new RuntimeException("information_schema unavailable"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 0));

        assertTrue(exception.getMessage().contains("迁移状态异常"));

        verifyNoInteractions(orderMapper, walletService, pointsAccountService,
                platformReserveService, productMapper, walletRecordMapper,
                platformFlowMapper);
    }

    @Test
    void shouldUseReceivePaymentAndWriteFullSnapshotForZeroPointsAfterMigration() {

        // 迁移后：不使用积分也必须同时增加 balance 与 held，并写入完整快照
        stubHappyPath("150.00");

        orderService.payOrder(TOKEN, ORDER_ID, 0);

        verify(platformAccountMapper).receivePayment(PLATFORM_ACCOUNT_ID, bd("150.00"));
        verify(platformAccountMapper, never()).addBalance(anyLong(), any());

        verify(orderMapper).payPendingOrderWithPoints(
                eq(ORDER_ID),
                eq(USER_ID),
                any(),
                eq(0),
                eq(bd("0.00")),
                eq(bd("150.00"))
        );
        verify(orderMapper, never()).payPendingOrder(anyLong(), anyLong(), any());

        verify(orderItemMapper).updatePointsAmounts(100L, bd("0.00"), bd("100.00"), 0);
        verify(orderItemMapper).updatePointsAmounts(101L, bd("0.00"), bd("50.00"), 0);

        verify(merchantOrderMapper).updatePointsAmounts(10L, ORDER_ID, bd("0.00"), bd("100.00"));
        verify(merchantOrderMapper).updatePointsAmounts(11L, ORDER_ID, bd("0.00"), bd("50.00"));

        verifyNoInteractions(pointsAccountService, platformReserveService);
    }

    @Test
    void shouldFailWhenZeroPointsSnapshotUpdateReturnsZero() {

        stubHappyPath("150.00");

        when(orderItemMapper.updatePointsAmounts(anyLong(), any(), any(), any()))
                .thenReturn(0);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 0));

        assertTrue(exception.getMessage().contains("订单明细金额更新失败"));
    }

    @Test
    void shouldRejectPointsPaymentBeforeMigration() {

        when(platformAccountMapper.probePointsMigration()).thenReturn(legacyProbe());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("积分支付尚未启用"));
        verify(orderMapper, never()).selectByIdForUpdate(anyLong());
        verify(walletService, never()).lockWallet(anyLong());
        verify(pointsAccountService, never()).lockAccount(anyLong());
    }

    @Test
    void shouldPayWithPointsAndAllocatePerItem() {

        stubHappyPath("150.00");

        orderService.payOrder(TOKEN, ORDER_ID, 3000);

        verify(walletService).deductBalance(5L, USER_ID, bd("120.00"));
        verify(pointsAccountService).lockAccount(USER_ID);
        verify(pointsAccountService).deductPoints(
                eq(USER_ID),
                eq(3000),
                eq("ORDER_POINTS_DEDUCT"),
                eq("ORDER-POINTS-1"),
                any(),
                eq(ORDER_ID),
                isNull(),
                eq("SYSTEM")
        );

        verify(platformAccountMapper).receivePayment(PLATFORM_ACCOUNT_ID, bd("120.00"));
        verify(platformAccountMapper, never()).addBalance(anyLong(), any());

        verify(platformReserveService).reservePointsSubsidy(
                ORDER_ID, 10L, 100L, 20L, 2000, bd("20.00"));
        verify(platformReserveService).reservePointsSubsidy(
                ORDER_ID, 11L, 101L, 21L, 1000, bd("10.00"));

        verify(orderMapper).payPendingOrderWithPoints(
                eq(ORDER_ID),
                eq(USER_ID),
                any(),
                eq(3000),
                eq(bd("30.00")),
                eq(bd("120.00"))
        );

        verify(orderItemMapper).updatePointsAmounts(100L, bd("20.00"), bd("80.00"), 2000);
        verify(orderItemMapper).updatePointsAmounts(101L, bd("10.00"), bd("40.00"), 1000);

        verify(merchantOrderMapper).updatePointsAmounts(10L, ORDER_ID, bd("20.00"), bd("80.00"));
        verify(merchantOrderMapper).updatePointsAmounts(11L, ORDER_ID, bd("10.00"), bd("40.00"));
    }

    @Test
    void shouldRecordPlatformFlowWithActualCashOnly() {

        stubHappyPath("150.00");

        orderService.payOrder(TOKEN, ORDER_ID, 3000);

        ArgumentCaptor<PlatformFlow> captor = ArgumentCaptor.forClass(PlatformFlow.class);

        verify(platformFlowMapper).insert(captor.capture());

        PlatformFlow flow = captor.getValue();

        assertDecimal("120.00", flow.getAmount());
        assertDecimal("1000.00", flow.getBalanceBefore());
        assertDecimal("1120.00", flow.getBalanceAfter());
        assertEquals("ORDER_PAYMENT", flow.getRecordType());
    }

    @Test
    void shouldRejectPointsNotMultipleOfHundred() {

        assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 150));

        verify(orderMapper, never()).selectByIdForUpdate(anyLong());
        verify(walletService, never()).lockWallet(anyLong());
    }

    @Test
    void shouldRejectWhenPointsBalanceInsufficient() {

        stubHappyPath("150.00");

        PointsAccount account = new PointsAccount();
        account.setUserId(USER_ID);
        account.setBalance(2000);

        when(pointsAccountService.lockAccount(USER_ID)).thenReturn(account);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("积分余额不足"));

        verify(pointsAccountService, never()).deductPoints(
                anyLong(), anyInt(), any(), any(), any(), any(), any(), any());
        verify(orderMapper, never()).payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any());
        verify(platformReserveService, never()).reservePointsSubsidy(
                anyLong(), anyLong(), anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void shouldRejectWhenDiscountExceedsOrderAmount() {

        stubOrderWithSingleItem("100.00");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 10100));

        assertTrue(exception.getMessage().contains("不能超过订单金额"));
        verify(walletService, never()).lockWallet(anyLong());
        verify(pointsAccountService, never()).lockAccount(anyLong());
    }

    @Test
    void shouldRejectWhenCashPayBelowOneCent() {

        stubOrderWithSingleItem("30.00");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("至少为0.01元"));
        verify(walletService, never()).lockWallet(anyLong());
    }

    @Test
    void shouldPropagateReserveFailureAndNotMarkOrderPaid() {

        stubHappyPath("150.00");

        when(platformReserveService.reservePointsSubsidy(
                anyLong(), anyLong(), anyLong(), anyLong(), anyInt(), any()))
                .thenThrow(new BusinessException("准备金预留失败"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("准备金预留失败"));
        verify(orderMapper, never()).payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any());
        verify(platformFlowMapper, never()).insert(any(PlatformFlow.class));
    }

    @Test
    void shouldPropagateWalletFailureBeforePointsDeduction() {

        stubHappyPath("150.00");

        doThrow(new IllegalArgumentException("钱包余额不足，请先充值"))
                .when(walletService).deductBalance(5L, USER_ID, bd("120.00"));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("钱包余额不足"));
        verify(pointsAccountService, never()).lockAccount(anyLong());
        verify(platformAccountMapper, never()).receivePayment(anyLong(), any());
    }

    @Test
    void shouldRejectPaidOrderWithoutAnyMoneyMovement() {

        Order order = order("150.00");
        order.setStatus("PAID");

        when(orderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(order);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        assertTrue(exception.getMessage().contains("已支付"));
        verify(walletService, never()).lockWallet(anyLong());
        verifyNoInteractions(pointsAccountService, platformReserveService);
    }

    @Test
    void shouldFailWhenOrderConditionalUpdateReturnsZero() {

        stubHappyPath("150.00");

        when(orderMapper.payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any())).thenReturn(0);

        assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        verify(merchantOrderMapper, never()).markPaidByOrderId(anyLong());
    }

    @Test
    void shouldFailWhenPlatformReceiveReturnsZero() {

        stubHappyPath("150.00");

        when(platformAccountMapper.receivePayment(eq(PLATFORM_ACCOUNT_ID), any()))
                .thenReturn(0);

        assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        verify(platformReserveService, never()).reservePointsSubsidy(
                anyLong(), anyLong(), anyLong(), anyLong(), anyInt(), any());
        verify(orderMapper, never()).payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any());
    }

    @Test
    void shouldOnlyChargeOnceAcrossSequentialDuplicateRequests() {

        Order pending = order("150.00");
        Order paid = order("150.00");
        paid.setStatus("PAID");

        when(orderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(pending, paid);

        stubSharedSideEffects("150.00");

        orderService.payOrder(TOKEN, ORDER_ID, 3000);

        assertThrows(IllegalArgumentException.class,
                () -> orderService.payOrder(TOKEN, ORDER_ID, 3000));

        verify(walletService, times(1)).deductBalance(5L, USER_ID, bd("120.00"));
        verify(pointsAccountService, times(1)).deductPoints(
                anyLong(), anyInt(), any(), any(), any(), any(), any(), any());
        verify(platformAccountMapper, times(1)).receivePayment(anyLong(), any());
        verify(platformReserveService, times(2)).reservePointsSubsidy(
                anyLong(), anyLong(), anyLong(), anyLong(), anyInt(), any());
    }

    private void stubHappyPath(String totalAmount) {

        when(orderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(order(totalAmount));

        stubSharedSideEffects(totalAmount);
    }

    private void stubOrderWithSingleItem(String totalAmount) {

        when(orderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(order(totalAmount));

        MerchantOrder merchantOrder = merchantOrder(10L, 20L);
        OrderItem item = orderItem(100L, 10L, totalAmount, 1L);

        when(merchantOrderMapper.selectByOrderIdForUpdate(ORDER_ID))
                .thenReturn(List.of(merchantOrder));
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(anyList()))
                .thenReturn(List.of(item));

        when(merchantOrderMapper.markPaidByOrderId(ORDER_ID)).thenReturn(1);
        when(merchantOrderMapper.updatePointsAmounts(anyLong(), anyLong(), any(), any()))
                .thenReturn(1);
        when(orderItemMapper.updatePointsAmounts(anyLong(), any(), any(), any()))
                .thenReturn(1);
        when(productMapper.increaseSales(anyLong(), anyInt())).thenReturn(1);
    }

    private void stubSharedSideEffects(String totalAmount) {

        MerchantOrder first = merchantOrder(10L, 20L);
        MerchantOrder second = merchantOrder(11L, 21L);

        OrderItem firstItem = orderItem(100L, 10L, "100.00", 1L);
        OrderItem secondItem = orderItem(101L, 11L, "50.00", 2L);

        when(merchantOrderMapper.selectByOrderIdForUpdate(ORDER_ID))
                .thenReturn(List.of(first, second));
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(anyList()))
                .thenReturn(List.of(firstItem, secondItem));

        Wallet wallet = new Wallet();
        wallet.setId(5L);
        wallet.setUserId(USER_ID);

        when(walletService.lockWallet(USER_ID)).thenReturn(wallet);

        PointsAccount pointsAccount = new PointsAccount();
        pointsAccount.setUserId(USER_ID);
        pointsAccount.setBalance(5000);

        when(pointsAccountService.lockAccount(USER_ID)).thenReturn(pointsAccount);

        PlatformAccount platformAccount = new PlatformAccount();
        platformAccount.setId(PLATFORM_ACCOUNT_ID);
        platformAccount.setBalance(bd("1000.00"));

        when(platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID))
                .thenReturn(platformAccount);
        when(platformAccountMapper.receivePayment(eq(PLATFORM_ACCOUNT_ID), any()))
                .thenReturn(1);
        when(platformAccountMapper.addBalance(eq(PLATFORM_ACCOUNT_ID), any()))
                .thenReturn(1);

        when(walletRecordMapper.insert(any(WalletRecord.class))).thenReturn(1);
        when(platformFlowMapper.insert(any(PlatformFlow.class))).thenReturn(1);

        when(orderMapper.payPendingOrderWithPoints(
                anyLong(), anyLong(), any(), any(), any(), any())).thenReturn(1);
        when(orderMapper.payPendingOrder(anyLong(), anyLong(), any())).thenReturn(1);

        when(merchantOrderMapper.markPaidByOrderId(ORDER_ID)).thenReturn(2);
        when(merchantOrderMapper.updatePointsAmounts(anyLong(), anyLong(), any(), any()))
                .thenReturn(1);
        when(orderItemMapper.updatePointsAmounts(anyLong(), any(), any(), any()))
                .thenReturn(1);
        when(productMapper.increaseSales(anyLong(), anyInt())).thenReturn(1);
    }

    private PointsMigrationProbe readyProbe() {
        return probe(5, 6, 18, 7, 3, 3, 8, 2, 2, 1, 1, 1, 7, 12);
    }

    private PointsMigrationProbe legacyProbe() {
        return probe(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7, 12);
    }

    private PointsMigrationProbe partialProbe() {
        return probe(0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 7, 12);
    }

    private PointsMigrationProbe probe(
            int accountColumns,
            int recordColumns,
            int subsidyColumns,
            int platformAccountColumns,
            int ordersColumns,
            int merchantOrderColumns,
            int orderItemColumns,
            int settlementRecordColumns,
            int pointsTables,
            int accountUserIndex,
            int recordBusinessNoIndex,
            int subsidyOrderItemIndex,
            int legacyTables,
            int legacyColumns) {

        PointsMigrationProbe probe = new PointsMigrationProbe();
        probe.setAccountColumns(accountColumns);
        probe.setRecordColumns(recordColumns);
        probe.setSubsidyColumns(subsidyColumns);
        probe.setPlatformAccountColumns(platformAccountColumns);
        probe.setOrdersColumns(ordersColumns);
        probe.setMerchantOrderColumns(merchantOrderColumns);
        probe.setOrderItemColumns(orderItemColumns);
        probe.setSettlementRecordColumns(settlementRecordColumns);
        probe.setPointsTables(pointsTables);
        probe.setAccountUserIndex(accountUserIndex);
        probe.setRecordBusinessNoIndex(recordBusinessNoIndex);
        probe.setSubsidyOrderItemIndex(subsidyOrderItemIndex);
        probe.setLegacyTables(legacyTables);
        probe.setLegacyColumns(legacyColumns);

        return probe;
    }

    private Order order(String totalAmount) {

        Order order = new Order();
        order.setId(ORDER_ID);
        order.setOrderNo("NO-1");
        order.setUserId(USER_ID);
        order.setTotalAmount(bd(totalAmount));
        order.setStatus("PENDING");

        return order;
    }

    private MerchantOrder merchantOrder(Long id, Long merchantId) {

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setId(id);
        merchantOrder.setOrderId(ORDER_ID);
        merchantOrder.setMerchantId(merchantId);
        merchantOrder.setStatus("PENDING");

        return merchantOrder;
    }

    private OrderItem orderItem(Long id, Long merchantOrderId, String amount, Long productId) {

        OrderItem item = new OrderItem();
        item.setId(id);
        item.setMerchantOrderId(merchantOrderId);
        item.setAmount(bd(amount));
        item.setProductId(productId);
        item.setQuantity(1);

        return item;
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }
}
