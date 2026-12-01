package com.campus.backend;

import com.campus.backend.dto.PointsAccountResponse;
import com.campus.backend.dto.PointsRecordPageResponse;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.PointsRecord;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.mapper.PointsAccountMapper;
import com.campus.backend.mapper.PointsRecordMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.service.PointsAccountService;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 积分账户基础服务单元测试（Mockito，不连接数据库）。
 *
 * <p>覆盖首次创建、并发唯一性、余额增减、负余额、业务号幂等、
 * 流水分页与未登录拒绝。真实数据库事务与并发测试待迁移批准后执行。</p>
 */
class PointsAccountServiceTest {

    private static final Long USER_ID = 7L;

    private PointsAccountMapper pointsAccountMapper;

    private PointsRecordMapper pointsRecordMapper;

    private UserMapper userMapper;

    private JwtUtil jwtUtil;

    private PointsAccountService service;

    @BeforeEach
    void setUp() {
        pointsAccountMapper = mock(PointsAccountMapper.class);
        pointsRecordMapper = mock(PointsRecordMapper.class);
        userMapper = mock(UserMapper.class);
        jwtUtil = mock(JwtUtil.class);

        service = new PointsAccountService(
                pointsAccountMapper,
                pointsRecordMapper,
                userMapper,
                jwtUtil
        );
    }

    @Test
    void shouldCreateAccountWithZeroBalanceWhenAbsent() {

        PointsAccount created = account(1L, USER_ID, 0);

        when(pointsAccountMapper.selectByUserId(USER_ID))
                .thenReturn(null, created);
        when(pointsAccountMapper.insert(any(PointsAccount.class)))
                .thenReturn(1);

        PointsAccount result = service.getOrCreateAccount(USER_ID);

        assertSame(created, result);
        assertEquals(0, result.getBalance());
        verify(pointsAccountMapper, times(1))
                .insert(any(PointsAccount.class));
    }

    @Test
    void shouldReturnExistingAccountWhenConcurrentCreateHitsUniqueKey() {

        PointsAccount existing = account(2L, USER_ID, 8);

        when(pointsAccountMapper.selectByUserId(USER_ID))
                .thenReturn(null, existing);
        when(pointsAccountMapper.insert(any(PointsAccount.class)))
                .thenThrow(new DuplicateKeyException("uk_points_account_user"));

        PointsAccount result = service.getOrCreateAccount(USER_ID);

        assertSame(existing, result);
        assertEquals(8, result.getBalance());
    }

    @Test
    void shouldAddPointsAndWriteRecordInSameCall() {

        PointsAccount account = account(3L, USER_ID, 10);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("REWARD:1")).thenReturn(null);
        when(pointsRecordMapper.insert(any(PointsRecord.class))).thenReturn(1);
        when(pointsAccountMapper.addBalance(USER_ID, 5)).thenReturn(1);

        PointsAccount result = service.addPoints(
                USER_ID, 5, "ORDER_ITEM_REWARD", "REWARD:1",
                "订单奖励", 100L, 200L, "AUTO"
        );

        assertEquals(15, result.getBalance());

        ArgumentCaptor<PointsRecord> captor =
                ArgumentCaptor.forClass(PointsRecord.class);
        verify(pointsRecordMapper).insert(captor.capture());

        PointsRecord record = captor.getValue();
        assertEquals(5, record.getPoints());
        assertEquals(10, record.getBalanceBefore());
        assertEquals(15, record.getBalanceAfter());
        assertEquals("REWARD:1", record.getBusinessNo());
        assertEquals(100L, record.getOrderId());
        assertEquals(200L, record.getOrderItemId());
        assertEquals("AUTO", record.getGrantSource());

        verify(pointsAccountMapper, times(1)).addBalance(USER_ID, 5);
    }

    @Test
    void shouldAllowNegativeBalanceWhenDeducting() {

        PointsAccount account = account(4L, USER_ID, 3);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("DEDUCT:1")).thenReturn(null);
        when(pointsRecordMapper.insert(any(PointsRecord.class))).thenReturn(1);
        when(pointsAccountMapper.deductBalance(USER_ID, 10)).thenReturn(1);

        PointsAccount result = service.deductPoints(
                USER_ID, 10, "ORDER_POINTS_DEDUCT", "DEDUCT:1",
                "积分抵扣", 100L, null, "SYSTEM"
        );

        assertEquals(-7, result.getBalance());
        verify(pointsAccountMapper, times(1)).deductBalance(USER_ID, 10);
        verify(pointsAccountMapper, never()).addBalance(anyLong(), anyInt());
    }

    @Test
    void shouldTreatRepeatedBusinessNoAsIdempotent() {

        PointsAccount account = account(5L, USER_ID, 10);
        PointsRecord existing = new PointsRecord();
        existing.setId(88L);
        existing.setUserId(USER_ID);
        existing.setBusinessNo("REWARD:1");
        existing.setPoints(5);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("REWARD:1"))
                .thenReturn(existing);

        PointsAccount result = service.addPoints(
                USER_ID, 5, "ORDER_ITEM_REWARD", "REWARD:1",
                "订单奖励", 100L, 200L, "AUTO"
        );

        assertEquals(10, result.getBalance());
        verify(pointsRecordMapper, never()).insert(any(PointsRecord.class));
        verify(pointsAccountMapper, never()).addBalance(anyLong(), anyInt());
        verify(pointsAccountMapper, never()).deductBalance(anyLong(), anyInt());
    }

    @Test
    void shouldRejectBusinessNoOwnedByAnotherUser() {

        PointsAccount account = account(6L, USER_ID, 10);
        PointsRecord existing = new PointsRecord();
        existing.setUserId(99L);
        existing.setBusinessNo("SHARED:1");

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("SHARED:1"))
                .thenReturn(existing);

        assertThrows(BusinessException.class, () -> service.addPoints(
                USER_ID, 5, "ORDER_ITEM_REWARD", "SHARED:1",
                "订单奖励", null, null, "AUTO"
        ));

        verify(pointsRecordMapper, never()).insert(any(PointsRecord.class));
    }

    @Test
    void shouldReturnIdempotentlyWhenSameUserDuplicatesBusinessNoConcurrently() {

        PointsAccount account = account(9L, USER_ID, 10);

        PointsRecord concurrent = new PointsRecord();
        concurrent.setId(90L);
        concurrent.setUserId(USER_ID);
        concurrent.setBusinessNo("REWARD:RACE");
        concurrent.setPoints(5);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        // 第一次查询未命中，插入触发唯一键冲突后再次查询命中同一用户已落库流水
        when(pointsRecordMapper.selectByBusinessNoForUpdate("REWARD:RACE"))
                .thenReturn(null, concurrent);
        when(pointsRecordMapper.insert(any(PointsRecord.class)))
                .thenThrow(new DuplicateKeyException("uk_points_business_no"));

        PointsAccount result = service.addPoints(
                USER_ID, 5, "ORDER_ITEM_REWARD", "REWARD:RACE",
                "订单奖励", 100L, 200L, "AUTO"
        );

        assertEquals(10, result.getBalance());
        verify(pointsRecordMapper, times(2))
                .selectByBusinessNoForUpdate("REWARD:RACE");
        verify(pointsRecordMapper, times(1))
                .insert(any(PointsRecord.class));
        verify(pointsAccountMapper, never()).addBalance(anyLong(), anyInt());
        verify(pointsAccountMapper, never()).deductBalance(anyLong(), anyInt());
    }

    @Test
    void shouldRejectWhenAnotherUserDuplicatesBusinessNoConcurrently() {

        PointsAccount account = account(10L, USER_ID, 10);

        PointsRecord concurrent = new PointsRecord();
        concurrent.setId(91L);
        concurrent.setUserId(99L);
        concurrent.setBusinessNo("SHARED:RACE");

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("SHARED:RACE"))
                .thenReturn(null, concurrent);
        when(pointsRecordMapper.insert(any(PointsRecord.class)))
                .thenThrow(new DuplicateKeyException("uk_points_business_no"));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.deductPoints(
                        USER_ID, 5, "ORDER_POINTS_DEDUCT", "SHARED:RACE",
                        "积分抵扣", null, null, "SYSTEM")
        );

        assertTrue(exception.getMessage().contains("已被占用"));
        verify(pointsAccountMapper, never()).addBalance(anyLong(), anyInt());
        verify(pointsAccountMapper, never()).deductBalance(anyLong(), anyInt());
    }

    @Test
    void shouldRejectWhenDuplicateKeyHasNoVisibleRecord() {

        PointsAccount account = account(11L, USER_ID, 10);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("REWARD:LOST"))
                .thenReturn(null);
        when(pointsRecordMapper.insert(any(PointsRecord.class)))
                .thenThrow(new DuplicateKeyException("uk_points_business_no"));

        assertThrows(BusinessException.class, () -> service.addPoints(
                USER_ID, 5, "ORDER_ITEM_REWARD", "REWARD:LOST",
                "订单奖励", 100L, 200L, "AUTO"
        ));

        verify(pointsAccountMapper, never()).addBalance(anyLong(), anyInt());
        verify(pointsAccountMapper, never()).deductBalance(anyLong(), anyInt());
    }

    @Test
    void shouldPageRecordsInDatabase() {

        when(jwtUtil.getUserId("token")).thenReturn(USER_ID);
        when(userMapper.selectById(USER_ID)).thenReturn(new User());

        PointsRecord record = new PointsRecord();
        record.setId(1L);
        record.setUserId(USER_ID);
        record.setPoints(5);

        when(pointsRecordMapper.selectCount(any())).thenReturn(25L);
        when(pointsRecordMapper.selectList(any())).thenReturn(List.of(record));

        PointsRecordPageResponse response = service.getRecords("token", 2, 10);

        assertEquals(25L, response.getTotal());
        assertEquals(2, response.getPage());
        assertEquals(10, response.getSize());
        assertEquals(3L, response.getTotalPages());
        assertEquals(1, response.getList().size());
        assertEquals(5, response.getList().get(0).getPoints());
    }

    @Test
    void shouldRejectInvalidPagination() {

        when(jwtUtil.getUserId("token")).thenReturn(USER_ID);
        when(userMapper.selectById(USER_ID)).thenReturn(new User());

        assertThrows(IllegalArgumentException.class,
                () -> service.getRecords("token", 0, 10));

        assertThrows(IllegalArgumentException.class,
                () -> service.getRecords("token", 1, 51));
    }

    @Test
    void shouldRejectMissingToken() {

        assertThrows(UnauthorizedException.class,
                () -> service.getRecords(null, 1, 10));
    }

    @Test
    void shouldExposeZeroAvailablePointsForNegativeBalance() {

        when(jwtUtil.getUserId("token")).thenReturn(USER_ID);
        when(userMapper.selectById(USER_ID)).thenReturn(new User());
        when(pointsAccountMapper.selectByUserId(USER_ID))
                .thenReturn(account(7L, USER_ID, -20));

        PointsAccountResponse response = service.getAccount("token");

        assertEquals(-20, response.getBalance());
        assertEquals(0, response.getAvailablePoints());
        assertTrue(response.getNegative());
        assertFalse(response.getAvailablePoints() < 0);
    }

    @Test
    void shouldFailWhenBalanceUpdateFailsAndRollbackRecordInsert() throws Exception {

        PointsAccount account = account(8L, USER_ID, 10);

        when(pointsAccountMapper.selectByUserId(USER_ID)).thenReturn(account);
        when(pointsAccountMapper.selectByUserIdForUpdate(USER_ID)).thenReturn(account);
        when(pointsRecordMapper.selectByBusinessNoForUpdate("REWARD:FAIL")).thenReturn(null);
        when(pointsRecordMapper.insert(any(PointsRecord.class))).thenReturn(1);
        when(pointsAccountMapper.addBalance(USER_ID, 5)).thenReturn(0);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.addPoints(
                        USER_ID, 5, "ORDER_ITEM_REWARD", "REWARD:FAIL",
                        "订单奖励", 100L, 200L, "AUTO")
        );

        assertTrue(exception.getMessage().contains("积分余额更新失败"));

        // 先写流水再改余额；余额更新失败抛出异常，由事务回滚已写流水
        InOrder inOrder = inOrder(pointsRecordMapper, pointsAccountMapper);
        inOrder.verify(pointsRecordMapper).insert(any(PointsRecord.class));
        inOrder.verify(pointsAccountMapper).addBalance(USER_ID, 5);

        Transactional transactional = PointsAccountService.class
                .getMethod("addPoints",
                        Long.class, int.class, String.class, String.class,
                        String.class, Long.class, Long.class, String.class)
                .getAnnotation(Transactional.class);

        assertNotNull(transactional);
        assertEquals(1, transactional.rollbackFor().length);
        assertSame(Exception.class, transactional.rollbackFor()[0]);
    }

    private PointsAccount account(Long id, Long userId, int balance) {

        PointsAccount account = new PointsAccount();
        account.setId(id);
        account.setUserId(userId);
        account.setBalance(balance);

        return account;
    }
}
