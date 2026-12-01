package com.campus.backend;

import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PointsSubsidyRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PointsSubsidyRecordMapper;
import com.campus.backend.service.PlatformReserveService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 平台准备金基础服务单元测试（Mockito，不连接数据库）。
 *
 * <p>覆盖：</p>
 * <ul>
 *   <li>free_amount 计算；</li>
 *   <li>首次预留只增加 reserved_amount 并写 RESERVED 台账，不动 balance/held_amount；</li>
 *   <li>重复预留幂等、金额/关联不一致拒绝；</li>
 *   <li>首次释放只减少 reserved_amount、台账更新为 RELEASED，不动 balance/held_amount；</li>
 *   <li>重复释放幂等、跨结算拒绝、台账缺失拒绝、准备金金额不一致拒绝；</li>
 *   <li>零抵扣明细不建台账、不释放准备金、不触碰账户字段；</li>
 *   <li>账户更新失败时不写台账、台账释放失败时抛异常以触发回滚；</li>
 *   <li>台账合计与账户 reserved_amount 对账；</li>
 *   <li>用内存串行锁模拟 platform_account 行锁，验证并发预留/并发释放只生效一次。</li>
 * </ul>
 *
 * <p>真实数据库行锁、真实事务回滚与并发效果不在本测试范围内，待迁移批准后另行执行。</p>
 */
class PlatformReserveServiceTest {

    private PlatformAccountMapper platformAccountMapper;

    private PointsSubsidyRecordMapper subsidyRecordMapper;

    private PlatformReserveService service;

    @BeforeEach
    void setUp() {
        platformAccountMapper = mock(PlatformAccountMapper.class);
        subsidyRecordMapper = mock(PointsSubsidyRecordMapper.class);

        service = new PlatformReserveService(
                platformAccountMapper,
                subsidyRecordMapper
        );
    }

    @Test
    void shouldCalculateFreeAmountAsBalanceMinusHeldMinusReserved() {

        PlatformAccount account = account(
                new BigDecimal("200.00"),
                new BigDecimal("120.00"),
                new BigDecimal("30.00")
        );

        assertDecimal("50.00", service.calculateFreeAmount(account));

        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account);

        assertDecimal("50.00", service.getFreeAmount());
        assertDecimal("120.00", service.getHeldAmount());
        assertDecimal("30.00", service.getReservedAmount());
    }

    @Test
    void shouldReserveAndCreateReservedLedgerRecord() {

        stubLockedAccount("200.00", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(null);
        when(platformAccountMapper.reservePointsSubsidy(
                eq(1L), eq(bd("12.00")))).thenReturn(1);
        when(subsidyRecordMapper.insert(any(PointsSubsidyRecord.class))).thenReturn(1);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("200.00"), bd("0.00"), bd("12.00")));

        PlatformAccount result = service.reservePointsSubsidy(
                1L, 10L, 100L, 20L, 1200, bd("12.00"));

        ArgumentCaptor<PointsSubsidyRecord> captor =
                ArgumentCaptor.forClass(PointsSubsidyRecord.class);

        verify(subsidyRecordMapper).insert(captor.capture());

        PointsSubsidyRecord saved = captor.getValue();

        assertEquals(1L, saved.getOrderId().longValue());
        assertEquals(10L, saved.getMerchantOrderId().longValue());
        assertEquals(100L, saved.getOrderItemId().longValue());
        assertEquals(20L, saved.getMerchantId().longValue());
        assertEquals(1200, saved.getPointsUsed().intValue());
        assertEquals("ACCRUED", saved.getStatus());
        assertEquals("RESERVED", saved.getReserveStatus());
        assertDecimal("12.00", saved.getSubsidyAmount());
        assertDecimal("12.00", saved.getReserveAmount());
        assertNotNull(saved.getReservedAt());
        assertNotNull(saved.getCreatedAt());

        assertDecimal("12.00", result.getReservedAmount());
        assertDecimal("200.00", result.getBalance());
        assertDecimal("0.00", result.getHeldAmount());
    }

    @Test
    void shouldNotModifyCashOrHeldWhenReserving() {

        stubLockedAccount("200.00", "80.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(null);
        when(platformAccountMapper.reservePointsSubsidy(
                eq(1L), eq(bd("12.00")))).thenReturn(1);
        when(subsidyRecordMapper.insert(any(PointsSubsidyRecord.class))).thenReturn(1);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("200.00"), bd("80.00"), bd("12.00")));

        PlatformAccount result = service.reservePointsSubsidy(
                1L, 10L, 100L, 20L, 1200, bd("12.00"));

        assertDecimal("200.00", result.getBalance());
        assertDecimal("80.00", result.getHeldAmount());
        assertDecimal("12.00", result.getReservedAmount());

        verify(platformAccountMapper, never()).addBalance(anyLong(), any());
        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
    }

    @Test
    void shouldReturnIdempotentlyWhenSameItemReservedAgain() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("248.00"), bd("48.00"), bd("12.00")));

        PlatformAccount result = service.reservePointsSubsidy(
                1L, 10L, 100L, 20L, 1200, bd("12.00"));

        assertDecimal("12.00", result.getReservedAmount());
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldReturnIdempotentlyWhenReserveAndSubsidyAmountsBothMatch() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("248.00"), bd("48.00"), bd("12.00")));

        PlatformAccount result = service.reservePointsSubsidy(
                1L, 10L, 100L, 20L, 1200, bd("12.00"));

        assertDecimal("12.00", result.getReservedAmount());
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldRejectReserveWhenSubsidyAmountDiffers() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setSubsidyAmount(bd("10.00"));

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("不一致"));
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldRejectReserveWhenSubsidyAmountIsNull() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setSubsidyAmount(null);

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("不一致"));
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldRejectReserveWhenExistingAmountDiffers() {

        PointsSubsidyRecord existing = reservedRecord(100L, "10.00");

        stubLockedAccount("248.00", "48.00", "10.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("不一致"));
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldRejectReserveWhenLedgerAlreadyReleased() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setReserveStatus("RELEASED");
        existing.setReleaseSettlementId(900L);

        stubLockedAccount("188.06", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("已释放"));
        verify(platformAccountMapper, never())
                .reservePointsSubsidy(anyLong(), any());
    }

    @Test
    void shouldRejectReserveWhenAccountUpdateReturnsZero() {

        stubLockedAccount("100.00", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(null);
        when(platformAccountMapper.reservePointsSubsidy(
                eq(1L), any(BigDecimal.class))).thenReturn(0);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("准备金不足"));
        verify(subsidyRecordMapper, never()).insert(any(PointsSubsidyRecord.class));
    }

    @Test
    void shouldRejectZeroDiscountReserveWithoutTouchingMappers() {

        assertThrows(IllegalArgumentException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1, BigDecimal.ZERO));

        verifyNoInteractions(platformAccountMapper, subsidyRecordMapper);
    }

    @Test
    void shouldRejectDuplicateInsertAndSignalRollback() {

        stubLockedAccount("200.00", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(null);
        when(platformAccountMapper.reservePointsSubsidy(
                eq(1L), any(BigDecimal.class))).thenReturn(1);
        when(subsidyRecordMapper.insert(any(PointsSubsidyRecord.class)))
                .thenThrow(new DuplicateKeyException("uk_subsidy_order_item"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00")));

        assertTrue(exception.getMessage().contains("禁止重复预留"));
    }

    @Test
    void shouldReleaseAndMarkLedgerReleased() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.releasePointsSubsidy(
                eq(1L), eq(bd("12.00")))).thenReturn(1);
        when(subsidyRecordMapper.markReleased(1L, 900L)).thenReturn(1);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("248.00"), bd("48.00"), bd("0.00")));

        PlatformAccount result = service.releasePointsSubsidy(
                100L, 900L, bd("12.00"));

        verify(subsidyRecordMapper).markReleased(1L, 900L);
        assertDecimal("0.00", result.getReservedAmount());
        assertDecimal("248.00", result.getBalance());
        assertDecimal("48.00", result.getHeldAmount());
    }

    @Test
    void shouldNotModifyCashOrHeldWhenReleasing() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.releasePointsSubsidy(
                eq(1L), eq(bd("12.00")))).thenReturn(1);
        when(subsidyRecordMapper.markReleased(1L, 900L)).thenReturn(1);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("248.00"), bd("48.00"), bd("0.00")));

        PlatformAccount result = service.releasePointsSubsidy(
                100L, 900L, bd("12.00"));

        assertDecimal("248.00", result.getBalance());
        assertDecimal("48.00", result.getHeldAmount());
        assertDecimal("0.00", result.getReservedAmount());

        verify(platformAccountMapper, never()).addBalance(anyLong(), any());
        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
    }

    @Test
    void shouldReturnIdempotentlyWhenSameSettlementReleasedAgain() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setReserveStatus("RELEASED");
        existing.setReleaseSettlementId(900L);

        stubLockedAccount("188.06", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("188.06"), bd("0.00"), bd("0.00")));

        PlatformAccount result = service.releasePointsSubsidy(
                100L, 900L, bd("12.00"));

        assertDecimal("0.00", result.getReservedAmount());
        verify(platformAccountMapper, never())
                .releasePointsSubsidy(anyLong(), any());
        verify(subsidyRecordMapper, never()).markReleased(anyLong(), anyLong());
    }

    @Test
    void shouldRejectReleaseWhenLedgerBelongsToAnotherSettlement() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setReserveStatus("RELEASED");
        existing.setReleaseSettlementId(901L);

        stubLockedAccount("188.06", "0.00", "0.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.releasePointsSubsidy(
                        100L, 900L, bd("12.00")));

        assertTrue(exception.getMessage().contains("其他结算记录"));
        verify(platformAccountMapper, never())
                .releasePointsSubsidy(anyLong(), any());
    }

    @Test
    void shouldRejectReleaseWhenLedgerMissingForDiscountedItem() {

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(null);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.releasePointsSubsidy(
                        100L, 900L, bd("12.00")));

        assertTrue(exception.getMessage().contains("补贴台账不存在"));
        verify(platformAccountMapper, never())
                .releasePointsSubsidy(anyLong(), any());
    }

    @Test
    void shouldReleaseZeroDiscountWithoutLedger() {

        when(platformAccountMapper.selectByIdIncludingReserve(1L))
                .thenReturn(account(bd("100.00"), bd("48.00"), bd("0.00")));

        PlatformAccount result = service.releasePointsSubsidy(
                100L, 900L, BigDecimal.ZERO);

        assertDecimal("0.00", result.getReservedAmount());
        assertDecimal("100.00", result.getBalance());
        assertDecimal("48.00", result.getHeldAmount());

        verify(platformAccountMapper, never()).releasePointsSubsidy(anyLong(), any());
        verify(platformAccountMapper, never()).addBalance(anyLong(), any());
        verify(platformAccountMapper, never()).deductBalance(anyLong(), any());
        verify(platformAccountMapper, never()).selectByIdForUpdate(any());
        verify(subsidyRecordMapper, never()).selectByOrderItemIdForUpdate(anyLong());
        verify(subsidyRecordMapper, never()).markReleased(anyLong(), anyLong());
    }

    @Test
    void shouldRejectReleaseWhenReserveAmountMismatch() {

        PointsSubsidyRecord existing = reservedRecord(100L, "10.00");

        stubLockedAccount("248.00", "48.00", "10.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.releasePointsSubsidy(
                        100L, 900L, bd("12.00")));

        assertTrue(exception.getMessage().contains("不一致"));
        verify(platformAccountMapper, never())
                .releasePointsSubsidy(anyLong(), any());
    }

    @Test
    void shouldSignalRollbackWhenMarkReleasedAffectsNoRow() {

        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");

        stubLockedAccount("248.00", "48.00", "12.00");
        when(subsidyRecordMapper.selectByOrderItemIdForUpdate(100L)).thenReturn(existing);
        when(platformAccountMapper.releasePointsSubsidy(
                eq(1L), any(BigDecimal.class))).thenReturn(1);
        when(subsidyRecordMapper.markReleased(1L, 900L)).thenReturn(0);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.releasePointsSubsidy(
                        100L, 900L, bd("12.00")));

        assertTrue(exception.getMessage().contains("台账释放失败"));
    }

    @Test
    void shouldReconcileReservedAmountWithLedger() {

        when(platformAccountMapper.selectByIdIncludingReserve(1L)).thenReturn(account(
                new BigDecimal("200.00"),
                new BigDecimal("40.00"),
                new BigDecimal("30.00")
        ));

        when(subsidyRecordMapper.sumReservedAmount())
                .thenReturn(new BigDecimal("30.00"));

        assertTrue(service.isReservedReconciled());

        when(subsidyRecordMapper.sumReservedAmount())
                .thenReturn(new BigDecimal("20.00"));

        assertFalse(service.isReservedReconciled());
    }

    @Test
    void shouldReserveConcurrentlyOnlyOnceForSameItem() throws Exception {

        ReserveFixture fixture = new ReserveFixture("200.00", "0.00", "0.00");
        fixture.bind(platformAccountMapper, subsidyRecordMapper);

        AtomicInteger success = new AtomicInteger();

        Callable<Void> task = () -> {
            startWait(fixture);
            try {
                service.reservePointsSubsidy(
                        1L, 10L, 100L, 20L, 1200, bd("12.00"));
                success.incrementAndGet();
            } catch (BusinessException e) {
                // 预期失败分支（本用例不应发生）
            } finally {
                fixture.unlockIfHeld();
            }
            return null;
        };

        runConcurrently(task, task, fixture);

        assertEquals(1, fixture.reserveCalls.get());
        assertEquals(1, fixture.ledger.size());
        assertEquals(2, success.get());
        assertDecimal("12.00", fixture.reserved.get());
        assertDecimal("0.00", fixture.held.get());
        assertDecimal("200.00", fixture.balance.get());
    }

    @Test
    void shouldReleaseConcurrentlyOnlyOnceForSameSettlement() throws Exception {

        ReserveFixture fixture = new ReserveFixture("248.00", "48.00", "12.00");
        PointsSubsidyRecord existing = reservedRecord(100L, "12.00");
        existing.setId(1L);
        fixture.put(existing);
        fixture.bind(platformAccountMapper, subsidyRecordMapper);

        AtomicInteger success = new AtomicInteger();

        Callable<Void> task = () -> {
            startWait(fixture);
            try {
                service.releasePointsSubsidy(
                        100L, 900L, bd("12.00"));
                success.incrementAndGet();
            } catch (BusinessException e) {
                // 预期失败分支（本用例不应发生）
            } finally {
                fixture.unlockIfHeld();
            }
            return null;
        };

        runConcurrently(task, task, fixture);

        assertEquals(1, fixture.releaseCalls.get());
        assertEquals("RELEASED", fixture.ledger.get(100L).getReserveStatus());
        assertEquals(2, success.get());
        assertDecimal("0.00", fixture.reserved.get());
        assertDecimal("48.00", fixture.held.get());
        assertDecimal("248.00", fixture.balance.get());
    }

    private void runConcurrently(
            Callable<Void> first,
            Callable<Void> second,
            ReserveFixture fixture) throws Exception {

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        fixture.start = start;

        try {
            Future<?> firstFuture = pool.submit(first);
            Future<?> secondFuture = pool.submit(second);

            start.countDown();

            firstFuture.get(5, TimeUnit.SECONDS);
            secondFuture.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private void startWait(ReserveFixture fixture) {
        try {
            fixture.start.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void stubLockedAccount(String balance, String held, String reserved) {

        when(platformAccountMapper.selectByIdForUpdate(1L))
                .thenReturn(account(bd(balance), bd(held), bd(reserved)));
    }

    private PointsSubsidyRecord reservedRecord(long orderItemId, String amount) {

        PointsSubsidyRecord record = new PointsSubsidyRecord();
        record.setId(orderItemId == 100L ? 1L : orderItemId);
        record.setOrderId(1L);
        record.setMerchantOrderId(10L);
        record.setOrderItemId(orderItemId);
        record.setMerchantId(20L);
        record.setPointsUsed(1200);
        record.setSubsidyAmount(bd(amount));
        record.setStatus("ACCRUED");
        record.setReserveAmount(bd(amount));
        record.setReserveStatus("RESERVED");
        record.setReservedAt(LocalDateTime.now());
        record.setCreatedAt(LocalDateTime.now());

        return record;
    }

    private static PlatformAccount account(
            BigDecimal balance,
            BigDecimal held,
            BigDecimal reserved) {

        PlatformAccount account = new PlatformAccount();
        account.setId(1L);
        account.setBalance(balance);
        account.setHeldAmount(held);
        account.setReservedAmount(reserved);

        return account;
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }

    /**
     * 用 ReentrantLock 模拟 platform_account 行锁：
     * selectByIdForUpdate 加锁，事务末尾 getAccount() 的 selectByIdIncludingReserve 解锁。
     *
     * <p>准备金原子的预留/释放只修改 reserved，balance 与 held 保持不变，
     * 用于验证职责拆分后本服务不再触碰现金字段。</p>
     */
    private static final class ReserveFixture {

        private final ReentrantLock dbLock = new ReentrantLock();

        private final AtomicReference<BigDecimal> balance;

        private final AtomicReference<BigDecimal> held;

        private final AtomicReference<BigDecimal> reserved;

        private final Map<Long, PointsSubsidyRecord> ledger = new ConcurrentHashMap<>();

        private final AtomicLong idSeq = new AtomicLong(1);

        private final AtomicInteger reserveCalls = new AtomicInteger();

        private final AtomicInteger releaseCalls = new AtomicInteger();

        private CountDownLatch start = new CountDownLatch(1);

        private ReserveFixture(String balance, String held, String reserved) {
            this.balance = new AtomicReference<>(bd(balance));
            this.held = new AtomicReference<>(bd(held));
            this.reserved = new AtomicReference<>(bd(reserved));
        }

        private void bind(
                PlatformAccountMapper platformAccountMapper,
                PointsSubsidyRecordMapper subsidyRecordMapper) {

            when(platformAccountMapper.selectByIdForUpdate(1L)).thenAnswer(invocation -> {
                dbLock.lock();
                return snapshot();
            });

            when(platformAccountMapper.selectByIdIncludingReserve(1L)).thenAnswer(invocation -> {
                PlatformAccount account = snapshot();
                unlockIfHeld();
                return account;
            });

            when(platformAccountMapper.reservePointsSubsidy(
                    eq(1L), any(BigDecimal.class))).thenAnswer(invocation -> {
                BigDecimal discount = invocation.getArgument(1);

                reserveCalls.incrementAndGet();

                BigDecimal free = balance.get()
                        .subtract(held.get())
                        .subtract(reserved.get());

                if (free.compareTo(discount) < 0) {
                    return 0;
                }

                // 只增加准备金，现金与托管保持不变
                reserved.set(reserved.get().add(discount));

                return 1;
            });

            when(platformAccountMapper.releasePointsSubsidy(
                    eq(1L), any(BigDecimal.class))).thenAnswer(invocation -> {
                BigDecimal discount = invocation.getArgument(1);

                releaseCalls.incrementAndGet();

                if (reserved.get().compareTo(discount) < 0) {
                    return 0;
                }

                // 只减少准备金，现金与托管保持不变
                reserved.set(reserved.get().subtract(discount));

                return 1;
            });

            when(subsidyRecordMapper.selectByOrderItemIdForUpdate(anyLong()))
                    .thenAnswer(invocation -> ledger.get(invocation.getArgument(0)));

            when(subsidyRecordMapper.insert(any(PointsSubsidyRecord.class)))
                    .thenAnswer(invocation -> {
                        PointsSubsidyRecord record = invocation.getArgument(0);
                        record.setId(idSeq.getAndIncrement());

                        PointsSubsidyRecord previous =
                                ledger.putIfAbsent(record.getOrderItemId(), record);

                        if (previous != null) {
                            throw new DuplicateKeyException("uk_subsidy_order_item");
                        }

                        return 1;
                    });

            when(subsidyRecordMapper.markReleased(anyLong(), anyLong()))
                    .thenAnswer(invocation -> {
                        Long id = invocation.getArgument(0);
                        Long settlementRecordId = invocation.getArgument(1);

                        for (PointsSubsidyRecord record : ledger.values()) {
                            if (id.equals(record.getId())
                                    && "RESERVED".equals(record.getReserveStatus())) {
                                record.setReserveStatus("RELEASED");
                                record.setStatus("SETTLED");
                                record.setReleaseSettlementId(settlementRecordId);
                                record.setSettlementRecordId(settlementRecordId);
                                record.setReleasedAt(LocalDateTime.now());
                                record.setSettledAt(LocalDateTime.now());
                                return 1;
                            }
                        }

                        return 0;
                    });
        }

        private PlatformAccount snapshot() {
            return account(balance.get(), held.get(), reserved.get());
        }

        private void put(PointsSubsidyRecord record) {
            ledger.put(record.getOrderItemId(), record);
        }

        private void unlockIfHeld() {
            if (dbLock.isHeldByCurrentThread()) {
                dbLock.unlock();
            }
        }
    }
}
