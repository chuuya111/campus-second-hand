package com.campus.backend.task;

import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.service.MerchantOrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 商家子订单自动确认收货定时任务。
 *
 * <p>按子订单 ID 游标分批扫描达到 7 天期限的 PAID 子订单，逐条调用与手动确认
 * 共用的确认收货/结算逻辑。单条失败只记录日志并继续向后扫描，失败订单保留
 * PAID 状态，下一次定时任务会重新查询并重试。</p>
 */
@Component
public class AutoConfirmScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(AutoConfirmScheduler.class);

    /** 单批查询条数 */
    private final int batchSize;

    /** 单次任务最多扫描条数，避免数据量异常时任务无限运行 */
    private final int maxPerRun;

    private final MerchantOrderMapper merchantOrderMapper;
    private final MerchantOrderService merchantOrderService;

    public AutoConfirmScheduler(
            MerchantOrderMapper merchantOrderMapper,
            MerchantOrderService merchantOrderService,
            @Value("${campus.auto-confirm.batch-size:200}") int batchSize,
            @Value("${campus.auto-confirm.max-per-run:2000}") int maxPerRun) {

        this.merchantOrderMapper = merchantOrderMapper;
        this.merchantOrderService = merchantOrderService;
        this.batchSize = Math.max(1, batchSize);
        this.maxPerRun = Math.max(1, maxPerRun);
    }

    /**
     * 默认每天凌晨 3 点执行，可通过 campus.auto-confirm.cron 覆盖。
     *
     * <p>每一页都以“上一页最后一条子订单 ID”为游标向后查询，因此即使最早的
     * 一批订单持续失败，也不会阻塞 ID 更大的订单；失败订单在本次任务中会因
     * 游标前进而被跳过，并在下一次任务中重新参与扫描。</p>
     */
    @Scheduled(cron = "${campus.auto-confirm.cron:0 0 3 * * ?}")
    public void autoConfirmExpiredMerchantOrders() {

        LocalDateTime cutoff = LocalDateTime.now()
                .minusDays(MerchantOrderService.AUTO_CONFIRM_DAYS);

        long cursor = 0L;
        int scanned = 0;
        int success = 0;
        int failed = 0;

        while (scanned < maxPerRun) {

            int limit = Math.min(batchSize, maxPerRun - scanned);

            List<Long> merchantOrderIds = merchantOrderMapper
                    .selectAutoConfirmCandidateIds(cutoff, cursor, limit);

            if (merchantOrderIds == null || merchantOrderIds.isEmpty()) {
                break;
            }

            for (Long merchantOrderId : merchantOrderIds) {

                try {
                    merchantOrderService.autoConfirmReceipt(merchantOrderId);
                    success++;
                } catch (Exception e) {
                    failed++;
                    log.warn("自动确认收货失败，merchantOrderId={}",
                            merchantOrderId, e);
                }
            }

            scanned += merchantOrderIds.size();

            long lastId = merchantOrderIds.get(merchantOrderIds.size() - 1);

            // 游标必须严格前进，防止异常数据导致重复扫描同一批订单
            if (lastId <= cursor) {
                log.warn("自动确认收货游标未前进，已终止本次扫描，lastId={}", lastId);
                break;
            }

            cursor = lastId;

            // 不足一页说明已扫描到末尾
            if (merchantOrderIds.size() < limit) {
                break;
            }
        }

        if (scanned >= maxPerRun) {
            log.warn("自动确认收货已达到单次最大扫描量 {}，剩余订单将在下次任务继续处理",
                    maxPerRun);
        }

        if (scanned > 0) {
            log.info("自动确认收货任务完成：扫描={}，成功={}，失败={}",
                    scanned, success, failed);
        }
    }
}
