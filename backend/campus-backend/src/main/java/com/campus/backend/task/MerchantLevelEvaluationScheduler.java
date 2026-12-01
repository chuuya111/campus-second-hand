package com.campus.backend.task;

import com.campus.backend.dto.EvaluationOutcome;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.service.MerchantLevelEvaluationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;

/**
 * 商家动态等级月度评估定时任务。
 *
 * <p>默认每月 1 日 04:30 执行，与 A7 每天 03:00 的自动确认任务错开；可通过
 * campus.merchant-level.cron 覆盖。按商家 ID 游标分页，每个商家独立事务，
 * 单个商家失败只记录日志并继续处理后续商家，失败商家在后续任务中会重新评估。</p>
 */
@Component
public class MerchantLevelEvaluationScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(MerchantLevelEvaluationScheduler.class);

    private final MerchantMapper merchantMapper;
    private final MerchantLevelEvaluationService evaluationService;
    private final int batchSize;
    private final int maxPerRun;

    public MerchantLevelEvaluationScheduler(
            MerchantMapper merchantMapper,
            MerchantLevelEvaluationService evaluationService,
            @Value("${campus.merchant-level.batch-size:200}") int batchSize,
            @Value("${campus.merchant-level.max-per-run:5000}") int maxPerRun) {

        this.merchantMapper = merchantMapper;
        this.evaluationService = evaluationService;
        this.batchSize = Math.max(1, batchSize);
        this.maxPerRun = Math.max(1, maxPerRun);
    }

    @Scheduled(cron = "${campus.merchant-level.cron:0 30 4 1 * ?}")
    public void runMonthlyEvaluation() {

        runForPeriod(YearMonth.now().toString(), LocalDateTime.now());
    }

    /**
     * 执行指定评估周期。重复调用时已处理商家会被幂等跳过，不会重复累计风险。
     */
    public EvaluationRunSummary runForPeriod(String period, LocalDateTime now) {

        EvaluationRunSummary summary = new EvaluationRunSummary();

        long cursor = 0L;
        int scanned = 0;

        while (scanned < maxPerRun) {

            int limit = Math.min(batchSize, maxPerRun - scanned);

            List<Long> merchantIds =
                    merchantMapper.selectApprovedMerchantIds(cursor, limit);

            if (merchantIds == null || merchantIds.isEmpty()) {
                break;
            }

            for (Long merchantId : merchantIds) {

                try {
                    EvaluationOutcome outcome = evaluationService
                            .evaluateMerchant(merchantId, period, now);

                    summary.record(outcome);

                } catch (Exception e) {
                    // 单商家失败隔离：事务已回滚，不影响其他商家
                    summary.failed++;
                    log.warn("商家等级自动评估失败，merchantId={}, period={}",
                            merchantId, period, e);
                }
            }

            scanned += merchantIds.size();

            long lastId = merchantIds.get(merchantIds.size() - 1);

            if (lastId <= cursor) {
                log.warn("商家等级评估游标未前进，已终止本次扫描，lastId={}", lastId);
                break;
            }

            cursor = lastId;

            if (merchantIds.size() < limit) {
                break;
            }
        }

        if (scanned >= maxPerRun) {
            log.warn("商家等级评估达到单次最大扫描量 {}，剩余商家将在下次任务处理",
                    maxPerRun);
        }

        log.info("商家等级月度评估完成：周期={}，评估={}，升级={}，降级={}，跳过={}，失败={}",
                period,
                summary.evaluated,
                summary.upgraded,
                summary.downgraded,
                summary.skipped,
                summary.failed);

        return summary;
    }

    /**
     * 单次任务统计结果。
     */
    public static class EvaluationRunSummary {

        private int evaluated;
        private int upgraded;
        private int downgraded;
        private int skipped;
        private int failed;

        private void record(EvaluationOutcome outcome) {

            evaluated++;

            if (outcome == EvaluationOutcome.UPGRADE) {
                upgraded++;
            } else if (outcome == EvaluationOutcome.DOWNGRADE) {
                downgraded++;
            } else if (outcome == EvaluationOutcome.NONE) {
                // 正常评估但等级不变，不计入跳过
            } else {
                skipped++;
            }
        }

        public int getEvaluated() {
            return evaluated;
        }

        public int getUpgraded() {
            return upgraded;
        }

        public int getDowngraded() {
            return downgraded;
        }

        public int getSkipped() {
            return skipped;
        }

        public int getFailed() {
            return failed;
        }
    }
}
