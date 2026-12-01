package com.campus.backend;

import com.campus.backend.service.ReturnService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 退款申请 24 小时时间边界单元测试（纯逻辑）。
 *
 * <p>业务规则：{@code completed_at + 24h} 及之前允许申请，严格晚于才拒绝。</p>
 */
class ReturnTimeBoundaryTest {

    private static final LocalDateTime DEADLINE =
            LocalDateTime.of(2026, 11, 26, 12, 0, 0, 0);

    @Test
    void shouldAllowApplyOneSecondBeforeDeadline() {

        assertTrue(ReturnService.isReturnWindowOpen(
                DEADLINE.minusSeconds(1), DEADLINE));
    }

    @Test
    void shouldAllowApplyExactlyAtDeadline() {

        assertTrue(ReturnService.isReturnWindowOpen(DEADLINE, DEADLINE));
    }

    @Test
    void shouldRejectApplyOneSecondAfterDeadline() {

        assertFalse(ReturnService.isReturnWindowOpen(
                DEADLINE.plusSeconds(1), DEADLINE));
    }
}
