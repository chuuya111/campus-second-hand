package com.campus.backend;

import com.campus.backend.entity.Merchant;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PlatformReserveService;
import com.campus.backend.service.SettlementService;
import com.campus.backend.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 结算接入积分体系的单元测试（Mockito）。
 *
 * <p>仅验证代码分支、金额计算与调用约束，不代表真实 MySQL 行锁、并发或事务回滚验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class SettlementPointsTest {

    private static final Long MERCHANT_ORDER_ID = 10L;
    private static final Long ORDER_ID = 1L;
    private static final Long MERCHANT_ID = 7L;
    private static final Long MERCHANT_USER_ID = 9L;
    private static final Long WALLET_ID = 5L;
    private static final Long PLATFORM_ACCOUNT_ID = 1L;
    private static final String SUB_ORDER_NO = "MO202611260001";

    @Mock
    private MerchantOrderMapper merchantOrderMapper;
    @Mock
    private MerchantMapper merchantMapper;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private SettlementRecordMapper settlementRecordMapper;
    @Mock
    private WalletRecordMapper walletRecordMapper;
    @Mock
    private WalletMapper walletMapper;
    @Mock
    private PlatformAccountMapper platformAccountMapper;
    @Mock
    private PlatformFlowMapper platformFlowMapper;
    @Mock
    private WalletService walletService;
    @Mock
    private OrderService orderService;
    @Mock
    private PlatformReserveService platformReserveService;

    private SettlementService settlementService;

    @BeforeEach
    void setUp() {

        settlementService = new SettlementService(
                merchantOrderMapper,
                merchantMapper,
                orderItemMapper,
                settlementRecordMapper,
                walletRecordMapper,
                walletMapper,
                platformAccountMapper,
                platformFlowMapper,
                walletService,
                orderService,
                platformReserveService
        );

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setId(MERCHANT_ORDER_ID);
        merchantOrder.setOrderId(ORDER_ID);
        merchantOrder.setMerchantId(MERCHANT_ID);
        merchantOrder.setSubOrderNo(SUB_ORDER_NO);
        merchantOrder.setTotalAmount(bd("150.00"));
        lenient().when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID)).thenReturn(merchantOrder);

        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT_ID);
        merchant.setUserId(MERCHANT_USER_ID);
        merchant.setAuditStatus("APPROVED");
        merchant.setFeeRate(new BigDecimal("0.10"));
        lenient().when(merchantMapper.selectById(MERCHANT_ID)).thenReturn(merchant);

        Wallet wallet = new Wallet();
        wallet.setId(WALLET_ID);
        wallet.setUserId(MERCHANT_USER_ID);
        lenient().when(walletService.lockWallet(MERCHANT_USER_ID)).thenReturn(wallet);

        PlatformAccount platformAccount = new PlatformAccount();
        platformAccount.setId(PLATFORM_ACCOUNT_ID);
        platformAccount.setBalance(bd("1000.00"));
        lenient().when(platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID))
                .thenReturn(platformAccount);

        lenient().when(walletMapper.addBalance(WALLET_ID, MERCHANT_USER_ID, bd("135.00")))
                .thenReturn(1);

        AtomicLong recordId = new AtomicLong(1000L);
        lenient().when(settlementRecordMapper.insert(any(SettlementRecord.class)))
                .thenAnswer(invocation -> {
                    SettlementRecord record = invocation.getArgument(0);
                    record.setId(recordId.getAndIncrement());
                    return 1;
                });
    }

    @Test
    void shouldKeepLegacySettlementUnchangedWithoutTouchingNewStructures() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.LEGACY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(item(100L, "100.00"), item(101L, "50.00")));
        when(platformAccountMapper.deductBalance(PLATFORM_ACCOUNT_ID, bd("135.00")))
                .thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        verify(platformAccountMapper).deductBalance(PLATFORM_ACCOUNT_ID, bd("135.00"));
        verify(platformAccountMapper, never()).settleRelease(
                anyLong(), any(), any());
        verifyNoInteractions(platformReserveService);

        ArgumentCaptor<SettlementRecord> recordCaptor =
                ArgumentCaptor.forClass(SettlementRecord.class);
        verify(settlementRecordMapper, times(2)).insert(recordCaptor.capture());

        assertNull(recordCaptor.getAllValues().get(0).getCashPayAmount());
        assertNull(recordCaptor.getAllValues().get(0).getPointsDiscountAmount());

        ArgumentCaptor<PlatformFlow> flowCaptor =
                ArgumentCaptor.forClass(PlatformFlow.class);
        verify(platformFlowMapper, times(2)).insert(flowCaptor.capture());

        assertDecimal("-90.00", flowCaptor.getAllValues().get(0).getAmount());
        assertDecimal("-45.00", flowCaptor.getAllValues().get(1).getAmount());

        verify(walletMapper).addBalance(WALLET_ID, MERCHANT_USER_ID, bd("135.00"));
    }

    @Test
    void shouldReleaseHeldAndWriteSnapshotsForZeroPointsAfterMigration() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(
                        itemWithPoints(100L, "100.00", "0.00", "100.00"),
                        itemWithPoints(101L, "50.00", "0.00", "50.00")));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("150.00")))
                .thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        verify(platformAccountMapper).settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("150.00"));
        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verifyNoInteractions(platformReserveService);

        ArgumentCaptor<SettlementRecord> recordCaptor =
                ArgumentCaptor.forClass(SettlementRecord.class);
        verify(settlementRecordMapper, times(2)).insert(recordCaptor.capture());

        assertDecimal("100.00", recordCaptor.getAllValues().get(0).getCashPayAmount());
        assertDecimal("0.00", recordCaptor.getAllValues().get(0).getPointsDiscountAmount());
        assertDecimal("50.00", recordCaptor.getAllValues().get(1).getCashPayAmount());
    }

    @Test
    void shouldReleaseReservedAndKeepSellerAmountOnOriginalAmountWithPoints() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(
                        itemWithPoints(100L, "100.00", "20.00", "80.00"),
                        itemWithPoints(101L, "50.00", "0.00", "50.00")));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("130.00")))
                .thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        verify(platformAccountMapper).settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("130.00"));
        verify(platformReserveService).releasePointsSubsidy(
                100L, 1000L, bd("20.00"));
        verify(platformReserveService, never()).releasePointsSubsidy(
                eq(101L), anyLong(), any());

        ArgumentCaptor<PlatformFlow> flowCaptor =
                ArgumentCaptor.forClass(PlatformFlow.class);
        verify(platformFlowMapper, times(2)).insert(flowCaptor.capture());

        // 现金流水只记录 -S_i，不含积分抵扣
        assertDecimal("-90.00", flowCaptor.getAllValues().get(0).getAmount());
        assertDecimal("-45.00", flowCaptor.getAllValues().get(1).getAmount());

        ArgumentCaptor<SettlementRecord> recordCaptor =
                ArgumentCaptor.forClass(SettlementRecord.class);
        verify(settlementRecordMapper, times(2)).insert(recordCaptor.capture());

        assertDecimal("20.00", recordCaptor.getAllValues().get(0).getPointsDiscountAmount());
        assertDecimal("80.00", recordCaptor.getAllValues().get(0).getCashPayAmount());
        assertDecimal("100.00", recordCaptor.getAllValues().get(0).getTotalAmount());
        assertDecimal("90.00", recordCaptor.getAllValues().get(0).getSellerAmount());
    }

    @Test
    void shouldDeductReservedExactlyOnceForSingleItem() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Collections.singletonList(
                        itemWithPoints(100L, "100.00", "2.00", "98.00")));
        when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder("100.00"));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("90.00"), bd("98.00")))
                .thenReturn(1);
        when(walletMapper.addBalance(WALLET_ID, MERCHANT_USER_ID, bd("90.00")))
                .thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        // 准备金只在准备金服务中扣减一次；settleRelease 不再包含 reserved 参数
        verify(platformAccountMapper).settleRelease(
                PLATFORM_ACCOUNT_ID, bd("90.00"), bd("98.00"));
        verify(platformReserveService, times(1)).releasePointsSubsidy(
                100L, 1000L, bd("2.00"));
    }

    @Test
    void shouldDeductReservedBySumOfEachItemDiscountOnly() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(
                        itemWithPoints(100L, "100.00", "20.00", "80.00"),
                        itemWithPoints(101L, "50.00", "5.00", "45.00")));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("125.00")))
                .thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        verify(platformAccountMapper).settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("125.00"));
        verify(platformReserveService, times(1)).releasePointsSubsidy(
                100L, 1000L, bd("20.00"));
        verify(platformReserveService, times(1)).releasePointsSubsidy(
                101L, 1001L, bd("5.00"));
        verify(platformReserveService, times(2)).releasePointsSubsidy(
                anyLong(), anyLong(), any());
    }

    @Test
    void shouldFailWholeSettlementWhenSecondLedgerReleaseFails() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(
                        itemWithPoints(100L, "100.00", "20.00", "80.00"),
                        itemWithPoints(101L, "50.00", "5.00", "45.00")));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("125.00")))
                .thenReturn(1);
        when(platformReserveService.releasePointsSubsidy(100L, 1000L, bd("20.00")))
                .thenReturn(new PlatformAccount());
        when(platformReserveService.releasePointsSubsidy(101L, 1001L, bd("5.00")))
                .thenThrow(new BusinessException("准备金不足，释放失败"));

        assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        verify(platformReserveService, times(1)).releasePointsSubsidy(
                100L, 1000L, bd("20.00"));
        verify(walletMapper, never()).addBalance(anyLong(), anyLong(), any());
        verify(walletRecordMapper, never()).insert(any(WalletRecord.class));
    }

    @Test
    void shouldRejectSettlementWhenSnapshotMissingAfterMigration() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Collections.singletonList(item(100L, "100.00")));
        when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder("100.00"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        assertTrue(exception.getMessage().contains("快照"));
        verify(platformAccountMapper, never()).settleRelease(
                anyLong(), any(), any());
        verify(walletMapper, never()).addBalance(anyLong(), anyLong(), any());
    }

    @Test
    void shouldRejectSettlementWhenSnapshotDoesNotAddUp() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Collections.singletonList(
                        itemWithPoints(100L, "100.00", "20.00", "90.00")));
        when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder("100.00"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        assertTrue(exception.getMessage().contains("快照不一致"));
        verify(platformAccountMapper, never()).settleRelease(
                anyLong(), any(), any());
    }

    @Test
    void shouldRejectAllSettlementsWhenMigrationPartiallyApplied() {

        when(orderService.getMigrationState())
                .thenReturn(OrderService.MigrationState.PARTIAL_OR_INVALID);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        assertTrue(exception.getMessage().contains("迁移状态异常"));
        verifyNoInteractions(merchantMapper, orderItemMapper, settlementRecordMapper,
                walletMapper, walletRecordMapper, platformAccountMapper,
                platformFlowMapper, walletService, platformReserveService);
    }

    @Test
    void shouldFailAndRollbackWhenPlatformReleaseReturnsZero() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Arrays.asList(
                        itemWithPoints(100L, "100.00", "20.00", "80.00"),
                        itemWithPoints(101L, "50.00", "0.00", "50.00")));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("135.00"), bd("130.00")))
                .thenReturn(0);

        assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        verify(settlementRecordMapper, never()).insert(any(SettlementRecord.class));
        verify(platformFlowMapper, never()).insert(any(PlatformFlow.class));
        verify(walletMapper, never()).addBalance(anyLong(), anyLong(), any());
        verifyNoInteractions(platformReserveService);
    }

    @Test
    void shouldPropagateLedgerReleaseFailure() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(0);
        when(orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(MERCHANT_ORDER_ID)))
                .thenReturn(Collections.singletonList(
                        itemWithPoints(100L, "100.00", "20.00", "80.00")));
        when(merchantOrderMapper.selectById(MERCHANT_ORDER_ID))
                .thenReturn(merchantOrder("100.00"));
        when(platformAccountMapper.settleRelease(
                PLATFORM_ACCOUNT_ID, bd("90.00"), bd("80.00")))
                .thenReturn(1);
        when(platformReserveService.releasePointsSubsidy(100L, 1000L, bd("20.00")))
                .thenThrow(new BusinessException("补贴台账已释放，不能重复释放"));

        assertThrows(BusinessException.class,
                () -> settlementService.settleMerchantOrder(MERCHANT_ORDER_ID));

        verify(walletMapper, never()).addBalance(anyLong(), anyLong(), any());
    }

    @Test
    void shouldBeIdempotentWhenSettlementRecordsAlreadyExist() {

        when(orderService.getMigrationState()).thenReturn(OrderService.MigrationState.READY);
        when(settlementRecordMapper.countByMerchantOrderId(MERCHANT_ORDER_ID)).thenReturn(1);

        settlementService.settleMerchantOrder(MERCHANT_ORDER_ID);

        verifyNoInteractions(orderItemMapper, walletService, platformAccountMapper,
                platformReserveService, platformFlowMapper, walletMapper);
    }

    private MerchantOrder merchantOrder(String totalAmount) {

        MerchantOrder merchantOrder = new MerchantOrder();
        merchantOrder.setId(MERCHANT_ORDER_ID);
        merchantOrder.setOrderId(ORDER_ID);
        merchantOrder.setMerchantId(MERCHANT_ID);
        merchantOrder.setSubOrderNo(SUB_ORDER_NO);
        merchantOrder.setTotalAmount(bd(totalAmount));

        return merchantOrder;
    }

    private OrderItem item(Long id, String amount) {

        OrderItem orderItem = new OrderItem();
        orderItem.setId(id);
        orderItem.setMerchantOrderId(MERCHANT_ORDER_ID);
        orderItem.setPrice(bd(amount));
        orderItem.setQuantity(1);
        orderItem.setAmount(bd(amount));

        return orderItem;
    }

    private OrderItem itemWithPoints(
            Long id,
            String amount,
            String discount,
            String cash) {

        OrderItem orderItem = item(id, amount);
        orderItem.setPointsDiscountAmount(bd(discount));
        orderItem.setCashPayAmount(bd(cash));

        return orderItem;
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, bd(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }
}
