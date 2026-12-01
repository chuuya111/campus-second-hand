package com.campus.backend.task;

import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.service.OrderService;
import com.campus.backend.service.PointsGrantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 积分到期发放定时任务。
 *
 * <p>每日 03:30 执行，避开 03:00 的七天自动确认收货任务。
 * 按明细 ID 游标分页扫描，单条失败不影响其他明细；
 * 多实例并发时由数据库行锁与状态条件更新保证只发放一次。</p>
 */
@Component
public class PointsGrantScheduler {

    private static final Logger log = LoggerFactory.getLogger(PointsGrantScheduler.class);

    private final PointsGrantService pointsGrantService;
    private final OrderItemMapper orderItemMapper;
    private final OrderService orderService;

    @Value("${campus.points-grant.batch-size:200}")
    private int batchSize = 200;

    @Value("${campus.points-grant.max-per-run:5000}")
    private int maxPerRun = 5000;

    public PointsGrantScheduler(
            PointsGrantService pointsGrantService,
            OrderItemMapper orderItemMapper,
            OrderService orderService) {

        this.pointsGrantService = pointsGrantService;
        this.orderItemMapper = orderItemMapper;
        this.orderService = orderService;
    }

    @Scheduled(cron = "${campus.points-grant.cron:0 30 3 * * ?}")
    public void grantDuePoints() {
        runOnce();
    }

    /**
     * 执行一轮扫描（供定时调用与测试直接调用）。
     */
    public GrantRunSummary runOnce() {

        GrantRunSummary summary = new GrantRunSummary();

        if (orderService.getMigrationState() != OrderService.MigrationState.READY) {
            log.warn("积分迁移未完整，跳过本次积分发放");
            return summary;
        }

        LocalDateTime cutoff = PointsGrantService.cutoffBefore(LocalDateTime.now());
        long cursor = 0L;
        int processed = 0;

        while (processed < maxPerRun) {

            int limit = Math.min(batchSize, maxPerRun - processed);
            List<Long> candidateIds =
                    orderItemMapper.selectGrantCandidateIds(cutoff, cursor, limit);

            if (candidateIds == null || candidateIds.isEmpty()) {
                break;
            }

            for (Long orderItemId : candidateIds) {

                cursor = orderItemId;
                processed++;
                summary.scanned++;

                try {
                    if (pointsGrantService.grantPointsForItem(orderItemId)) {
                        summary.granted++;
                    } else {
                        summary.skipped++;
                    }
                } catch (Exception exception) {
                    summary.failed++;
                    log.error("积分发放失败，明细ID={}", orderItemId, exception);
                }
            }

            if (candidateIds.size() < limit) {
                break;
            }
        }

        log.info("积分发放任务结束：扫描={}，发放={}，跳过={}，失败={}",
                summary.scanned, summary.granted, summary.skipped, summary.failed);

        return summary;
    }

    /**
     * 单轮执行统计。
     */
    public static class GrantRunSummary {

        private int scanned;
        private int granted;
        private int skipped;
        private int failed;

        public int getScanned() {
            return scanned;
        }

        public int getGranted() {
            return granted;
        }

        public int getSkipped() {
            return skipped;
        }

        public int getFailed() {
            return failed;
        }
    }
}
