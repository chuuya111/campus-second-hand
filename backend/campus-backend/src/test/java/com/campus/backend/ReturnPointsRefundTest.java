package com.campus.backend;

import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.PointsSubsidyRecord;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.PointsSubsidyRecordMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PointsAccountService;
import com.campus.backend.service.ReturnService;
import com.campus.backend.service.UserService;
import com.campus.backend.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * 退款接入积分体系的单元测试（Mockito）。
 *
 * <p>仅验证分支、金额与调用约束，不代表真实 MySQL 行锁、事务回滚或并发验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class ReturnPointsRefundTest {

    private static final Long RETURN_ID = 7L;
    private static final Long ITEM_ID = 1L;
    private static final Long MERCHANT_ORDER_ID = 2L;
    private static final Long ORDER_ID = 3L;
    private static final Long MERCHANT_ID = 5L;
    private static final Long MERCHANT_USER_ID = 100L;
    private static final Long BUYER_USER_ID = 200L;
    private static final Long MERCHANT_WALLET_ID = 11L;
    private static final Long BUYER_WALLET_ID = 12L;

    @Mock private ReturnRequestMapper returnRequestMapper;
    @Mock private OrderItemMapper orderItemMapper;
    @Mock private MerchantOrderMapper merchantOrderMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private MerchantMapper merchantMapper;
    @Mock private SettlementRecordMapper settlementRecordMapper;
    @Mock private WalletMapper walletMapper;
    @Mock private WalletRecordMapper walletRecordMapper;
    @Mock private PlatformAccountMapper platformAccountMapper;
    @Mock private PlatformFlowMapper platformFlowMapper;
    @Mock private PointsSubsidyRecordMapper pointsSubsidyRecordMapper;
    @Mock private WalletService walletService;
    @Mock private UserService userService;
    @Mock private PointsAccountService pointsAccountService;
    @Mock private OrderService orderService;

    private ReturnService returnService;

    @BeforeEach
    void setUp() {

        ZoneId zone = ZoneId.systemDefault();
        Clock clock = Clock.fixed(
                LocalDateTime.of(2026, 11, 26, 12, 0).atZone(zone).toInstant(), zone);

        returnService = new ReturnService(
                returnRequestMapper,
                orderItemMapper,
                merchantOrderMapper,
                orderMapper,
                merchantMapper,
                settlementRecordMapper,
                walletMapper,
                walletRecordMapper,
                platformAccountMapper,
                platformFlowMapper,
                pointsSubsidyRecordMapper,
                walletService,
                userService,
                pointsAccountService,
                orderService,
                clock
        );
    }

    @Test
    void shouldKeepLegacyRefundWithoutTouchingPointsOrSubsidy() {

        prepare(OrderService.MigrationState.LEGACY, item("100.00", null, null, null,
                "NONE"), "APPROVED", null);

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(platformAccountMapper).deductBalance(1L, bd("100.00"));
        verify(walletMapper).addBalance(BUYER_WALLET_ID, BUYER_USER_ID, bd("100.00"));
        verify(orderItemMapper, never()).markSkipped(anyLong());
        verify(orderItemMapper, never()).markClawedBack(anyLong(), any());
        verifyNoInteractions(pointsAccountService, pointsSubsidyRecordMapper);
    }

    @Test
    void shouldRefundCashAndSkipPointsWhenNoDiscount() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "0.00", "100.00", 0, "NONE"), "APPROVED", null);

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(platformAccountMapper).deductBalance(1L, bd("100.00"));
        verify(walletMapper).addBalance(BUYER_WALLET_ID, BUYER_USER_ID, bd("100.00"));
        verify(orderItemMapper).markSkipped(ITEM_ID);
        verifyNoInteractions(pointsAccountService, pointsSubsidyRecordMapper);
    }

    @Test
    void shouldRefundCashReturnPointsAndReverseSubsidy() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED",
                subsidy("SETTLED", "RELEASED", null));

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(walletMapper).addBalance(BUYER_WALLET_ID, BUYER_USER_ID, bd("80.00"));
        verify(platformAccountMapper).deductBalance(1L, bd("80.00"));
        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(2000), eq("RETURN_POINTS_REFUND"),
                eq("RETURN-POINTS-REFUND-7"), any(), eq(ORDER_ID), eq(ITEM_ID), eq("REFUND"));
        verify(pointsAccountService, never()).deductPoints(
                anyLong(), anyInt(), any(), any(), any(), anyLong(), anyLong(), any());
        verify(orderItemMapper).markSkipped(ITEM_ID);
        verify(pointsSubsidyRecordMapper).markReversed(anyLong(), eq(RETURN_ID));
        verify(platformAccountMapper, never()).releasePointsSubsidy(anyLong(), any());
    }

    @Test
    void shouldClawBackGrantedPointsOnApprovedRefund() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "GRANTED", 80), "APPROVED",
                subsidy("SETTLED", "RELEASED", null));

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(2000), eq("RETURN_POINTS_REFUND"),
                eq("RETURN-POINTS-REFUND-7"), any(), eq(ORDER_ID), eq(ITEM_ID), eq("REFUND"));
        verify(pointsAccountService).deductPoints(
                eq(BUYER_USER_ID), eq(80), eq("RETURN_POINTS_CLAWBACK"),
                eq("RETURN-POINTS-CLAWBACK-7"), any(), eq(ORDER_ID), eq(ITEM_ID), eq("REFUND"));
        verify(orderItemMapper).markClawedBack(eq(ITEM_ID), any());
        verify(orderItemMapper, never()).markSkipped(anyLong());
    }

    @Test
    void shouldNotRefundWhenAuditRejected() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "REJECTED", null);
        when(returnRequestMapper.auditPending(eq(RETURN_ID), eq("REJECTED"), any(), any()))
                .thenReturn(1);

        ReturnAuditRequest request = new ReturnAuditRequest();
        request.setDecision("REJECTED");
        request.setRemark("不同意退货");

        returnService.audit("Bearer token", RETURN_ID, request);

        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verifyNoInteractions(pointsAccountService, pointsSubsidyRecordMapper);
        verify(orderItemMapper, never()).markSkipped(anyLong());
    }

    @Test
    void shouldFailWhenSubsidyLedgerMissing() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED", null);

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));
    }

    @Test
    void shouldBeIdempotentWhenLedgerAlreadyReversedBySameReturn() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED",
                subsidy("REVERSED", "RELEASED", RETURN_ID));

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(pointsSubsidyRecordMapper, never()).markReversed(anyLong(), anyLong());
    }

    @Test
    void shouldRejectWhenLedgerReversedByOtherReturn() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED",
                subsidy("REVERSED", "RELEASED", 99L));

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));
    }

    @Test
    void shouldRejectWhenMigrationPartiallyApplied() {

        when(orderService.getMigrationState())
                .thenReturn(OrderService.MigrationState.PARTIAL_OR_INVALID);

        User currentUser = new User();
        currentUser.setId(MERCHANT_USER_ID);
        when(userService.getCurrentUser("Bearer token")).thenReturn(currentUser);

        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT_ID);
        merchant.setUserId(MERCHANT_USER_ID);
        merchant.setAuditStatus("APPROVED");
        when(merchantMapper.selectOne(any())).thenReturn(merchant);

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));

        verifyNoInteractions(returnRequestMapper, orderItemMapper,
                settlementRecordMapper, pointsAccountService, pointsSubsidyRecordMapper);
    }

    @Test
    void shouldRejectDuplicateAudit() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "0.00", "100.00", 0, "NONE"), "APPROVED", null);
        when(returnRequestMapper.auditPending(eq(RETURN_ID), eq("APPROVED"), any(), any()))
                .thenReturn(0);

        assertThrows(IllegalArgumentException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));

        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verify(orderItemMapper, never()).markSkipped(anyLong());
    }

    @Test
    void shouldPropagatePointsFailureBeforeSubsidyReversal() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED",
                subsidy("SETTLED", "RELEASED", null));
        when(pointsAccountService.addPoints(
                anyLong(), anyInt(), any(), any(), any(), anyLong(), anyLong(), any()))
                .thenThrow(new BusinessException("积分账户更新失败"));

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));

        verify(orderItemMapper, never()).markSkipped(anyLong());
        verify(pointsSubsidyRecordMapper, never()).markReversed(anyLong(), anyLong());
    }

    @Test
    void shouldRefundZeroCashItemWithoutFakeCashEntry() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "100.00", "0.00", 10000, "NONE"), "APPROVED",
                subsidy("SETTLED", "RELEASED", null));

        returnService.audit("Bearer token", RETURN_ID, approve());

        verify(walletMapper).deductBalance(
                eq(MERCHANT_WALLET_ID), eq(MERCHANT_USER_ID), eq(bd("90.00")));
        verify(platformAccountMapper).addBalance(eq(1L), eq(bd("90.00")));
        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verify(walletMapper, never()).addBalance(anyLong(), anyLong(), any());
        verify(pointsAccountService).addPoints(
                eq(BUYER_USER_ID), eq(10000), eq("RETURN_POINTS_REFUND"),
                eq("RETURN-POINTS-REFUND-7"), any(), eq(ORDER_ID), eq(ITEM_ID), eq("REFUND"));
        verify(orderItemMapper).markSkipped(ITEM_ID);
        verify(pointsSubsidyRecordMapper).markReversed(anyLong(), eq(RETURN_ID));
    }

    @Test
    void shouldRejectWhenSnapshotDoesNotAddUp() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "10.00", "80.00", 1000, "NONE"), "APPROVED", null);

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));

        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verify(orderItemMapper, never()).markSkipped(anyLong());
    }

    @Test
    void shouldRollbackWhenSubsidyReversalAffectsNoRow() {

        prepare(OrderService.MigrationState.READY,
                item("100.00", "20.00", "80.00", 2000, "NONE"), "APPROVED",
                subsidy("SETTLED", "RELEASED", null));
        when(pointsSubsidyRecordMapper.markReversed(anyLong(), anyLong())).thenReturn(0);

        assertThrows(BusinessException.class,
                () -> returnService.audit("Bearer token", RETURN_ID, approve()));

        verify(pointsSubsidyRecordMapper).markReversed(anyLong(), eq(RETURN_ID));
    }

    // ---------------------------------------------------------------- fixtures

    private void prepare(
            OrderService.MigrationState state,
            OrderItem orderItem,
            String decision,
            PointsSubsidyRecord subsidy) {

        lenient().when(orderService.getMigrationState()).thenReturn(state);

        ReturnRequest snapshot = returnRequest();
        lenient().when(returnRequestMapper.selectById(RETURN_ID)).thenReturn(snapshot);
        lenient().when(returnRequestMapper.selectByIdForUpdate(RETURN_ID)).thenReturn(snapshot);

        lenient().when(orderItemMapper.selectById(ITEM_ID)).thenReturn(orderItem);
        lenient().when(orderItemMapper.selectByIdWithPointsForUpdate(ITEM_ID))
                .thenReturn(orderItem);

        MerchantOrder merchantOrder = merchantOrder();
        lenient().when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder);
        lenient().when(merchantOrderMapper.selectByIdForUpdate(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder);

        lenient().when(orderMapper.selectByIdForUpdate(ORDER_ID)).thenReturn(order());

        User currentUser = new User();
        currentUser.setId(MERCHANT_USER_ID);
        lenient().when(userService.getCurrentUser("Bearer token")).thenReturn(currentUser);

        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT_ID);
        merchant.setUserId(MERCHANT_USER_ID);
        merchant.setAuditStatus("APPROVED");
        lenient().when(merchantMapper.selectOne(any())).thenReturn(merchant);

        lenient().when(settlementRecordMapper.selectOne(any()))
                .thenReturn(settlement(orderItem));

        lenient().when(returnRequestMapper.auditPending(
                eq(RETURN_ID), eq(decision), any(), any())).thenReturn(1);

        Wallet merchantWallet = wallet(MERCHANT_WALLET_ID);
        Wallet buyerWallet = wallet(BUYER_WALLET_ID);
        lenient().when(walletService.lockWallet(MERCHANT_USER_ID)).thenReturn(merchantWallet);
        lenient().when(walletService.lockWallet(BUYER_USER_ID)).thenReturn(buyerWallet);

        lenient().when(pointsAccountService.lockAccount(BUYER_USER_ID))
                .thenReturn(new PointsAccount());

        PlatformAccount platformAccount = new PlatformAccount();
        platformAccount.setId(1L);
        platformAccount.setBalance(bd("1000.00"));
        lenient().when(platformAccountMapper.selectByIdForUpdate(1L))
                .thenReturn(platformAccount);

        lenient().when(walletMapper.deductBalance(
                eq(MERCHANT_WALLET_ID), eq(MERCHANT_USER_ID), any())).thenReturn(1);
        lenient().when(platformAccountMapper.addBalance(eq(1L), any())).thenReturn(1);
        lenient().when(platformAccountMapper.deductBalance(eq(1L), any())).thenReturn(1);
        lenient().when(walletMapper.addBalance(
                eq(BUYER_WALLET_ID), eq(BUYER_USER_ID), any())).thenReturn(1);
        lenient().when(walletRecordMapper.insert(any(WalletRecord.class))).thenReturn(1);
        lenient().when(platformFlowMapper.insert(any(PlatformFlow.class))).thenReturn(1);

        if (subsidy != null) {
            lenient().when(pointsSubsidyRecordMapper
                    .selectByOrderItemIdForUpdate(ITEM_ID)).thenReturn(subsidy);
            lenient().when(pointsSubsidyRecordMapper.markReversed(anyLong(), anyLong()))
                    .thenReturn(1);
        }

        if (!"REJECTED".equals(decision)) {
            lenient().when(orderItemMapper.markSkipped(ITEM_ID)).thenReturn(1);
            lenient().when(orderItemMapper.markClawedBack(eq(ITEM_ID), any())).thenReturn(1);

            lenient().when(orderItemMapper.selectList(any()))
                    .thenReturn(java.util.Collections.singletonList(orderItem));
            lenient().when(returnRequestMapper.selectCount(any())).thenReturn(1L);
            lenient().when(merchantOrderMapper.markRefunded(MERCHANT_ORDER_ID))
                    .thenReturn(1);
            lenient().when(merchantOrderMapper.countNotRefundedByOrderId(ORDER_ID))
                    .thenReturn(1);
        }
    }

    private ReturnAuditRequest approve() {
        ReturnAuditRequest request = new ReturnAuditRequest();
        request.setDecision("APPROVED");
        return request;
    }

    private ReturnRequest returnRequest() {
        ReturnRequest request = new ReturnRequest();
        request.setId(RETURN_ID);
        request.setOrderItemId(ITEM_ID);
        request.setUserId(BUYER_USER_ID);
        request.setStatus("PENDING");
        return request;
    }

    private OrderItem item(
            String amount,
            String discount,
            String cash,
            Integer pointsUsed,
            String grantStatus) {
        return item(amount, discount, cash, pointsUsed, grantStatus, 0);
    }

    private OrderItem item(
            String amount,
            String discount,
            String cash,
            Integer pointsUsed,
            String grantStatus,
            int granted) {

        OrderItem item = new OrderItem();
        item.setId(ITEM_ID);
        item.setMerchantOrderId(MERCHANT_ORDER_ID);
        item.setProductId(500L);
        item.setQuantity(1);
        item.setPrice(bd(amount));
        item.setAmount(bd(amount));
        item.setPointsDiscountAmount(discount == null ? null : bd(discount));
        item.setCashPayAmount(cash == null ? null : bd(cash));
        item.setPointsUsed(pointsUsed);
        item.setPointsGrantStatus(grantStatus);
        item.setPointsGranted(granted);
        return item;
    }

    private MerchantOrder merchantOrder() {
        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setId(MERCHANT_ORDER_ID);
        merchantOrder.setOrderId(ORDER_ID);
        merchantOrder.setMerchantId(MERCHANT_ID);
        merchantOrder.setStatus("COMPLETED");
        merchantOrder.setSubOrderNo("MO202611260001");
        merchantOrder.setCompletedAt(LocalDateTime.now().minusHours(10));
        return merchantOrder;
    }

    private Order order() {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setOrderNo("SO202611260001");
        order.setUserId(BUYER_USER_ID);
        return order;
    }

    private SettlementRecord settlement(OrderItem orderItem) {
        SettlementRecord record = new SettlementRecord();
        record.setId(1000L);
        record.setOrderItemId(orderItem.getId());
        record.setStatus("SETTLED");
        record.setTotalAmount(orderItem.getAmount());
        record.setFeeAmount(bd("10.00"));
        record.setSellerAmount(bd("90.00"));
        return record;
    }

    private PointsSubsidyRecord subsidy(
            String status, String reserveStatus, Long returnRequestId) {
        PointsSubsidyRecord record = new PointsSubsidyRecord();
        record.setId(300L);
        record.setOrderItemId(ITEM_ID);
        record.setStatus(status);
        record.setReserveStatus(reserveStatus);
        record.setReserveAmount(bd("20.00"));
        record.setSubsidyAmount(bd("20.00"));
        record.setReturnRequestId(returnRequestId);
        return record;
    }

    private Wallet wallet(Long id) {
        Wallet wallet = new Wallet();
        wallet.setId(id);
        return wallet;
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
