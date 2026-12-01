package com.campus.backend.service;

import com.campus.backend.dto.AdminMerchantEvaluationResponse;
import com.campus.backend.dto.EvaluationOutcome;
import com.campus.backend.dto.MerchantEvaluationStats;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantLevelEvaluation;
import com.campus.backend.entity.MerchantLevelHistory;
import com.campus.backend.mapper.MerchantEvaluationStatsMapper;
import com.campus.backend.mapper.MerchantLevelEvaluationMapper;
import com.campus.backend.mapper.MerchantLevelHistoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 商家动态等级月度评估。
 *
 * <p>固定门槛（不得自行修改）：
 * <pre>
 * 目标等级  满意度   近12个月交易额   完成订单数
 * 2级       >=90%    >=1000 元        >=5
 * 3级       >=93%    >=5000 元        >=20
 * 4级       >=95%    >=15000 元       >=50
 * 5级       >=97%    >=30000 元       >=100
 * </pre>
 * 有效评价少于 10 条不允许升级。降级风险为满意度低于 80%（有效评价足够时）
 * 或交易额低于当前等级升级门槛的 60%，连续两次月度评估才降一级。</p>
 *
 * <p>自动调级复用 {@link MerchantService#feeRateForLevel(Integer)}，不引入第二套映射。</p>
 */
@Service
public class MerchantLevelEvaluationService {

    public static final int MIN_VALID_REVIEWS_FOR_UPGRADE = 10;

    public static final BigDecimal DOWNGRADE_SATISFACTION =
            new BigDecimal("80.00");

    public static final BigDecimal DOWNGRADE_AMOUNT_RATIO =
            new BigDecimal("0.60");

    public static final int NEW_MERCHANT_PROTECTION_DAYS = 90;

    public static final int MANUAL_PROTECTION_DAYS = 90;

    public static final String ACTION_UPGRADE = "UPGRADE";
    public static final String ACTION_DOWNGRADE = "DOWNGRADE";
    public static final String ACTION_NONE = "NONE";
    public static final String ACTION_PROTECTED = "PROTECTED";

    private static final Map<Integer, BigDecimal> UPGRADE_SATISFACTION = Map.of(
            2, new BigDecimal("90.00"),
            3, new BigDecimal("93.00"),
            4, new BigDecimal("95.00"),
            5, new BigDecimal("97.00")
    );

    private static final Map<Integer, BigDecimal> UPGRADE_AMOUNT = Map.of(
            2, new BigDecimal("1000.00"),
            3, new BigDecimal("5000.00"),
            4, new BigDecimal("15000.00"),
            5, new BigDecimal("30000.00")
    );

    private static final Map<Integer, Integer> UPGRADE_ORDERS = Map.of(
            2, 5,
            3, 20,
            4, 50,
            5, 100
    );

    private final MerchantMapper merchantMapper;
    private final MerchantLevelHistoryMapper historyMapper;
    private final MerchantLevelEvaluationMapper evaluationMapper;
    private final MerchantEvaluationStatsMapper statsMapper;
    private final AdminService adminService;

    public MerchantLevelEvaluationService(
            MerchantMapper merchantMapper,
            MerchantLevelHistoryMapper historyMapper,
            MerchantLevelEvaluationMapper evaluationMapper,
            MerchantEvaluationStatsMapper statsMapper,
            AdminService adminService) {

        this.merchantMapper = merchantMapper;
        this.historyMapper = historyMapper;
        this.evaluationMapper = evaluationMapper;
        this.statsMapper = statsMapper;
        this.adminService = adminService;
    }

    // ==================== 规则（纯函数，便于定向验证） ====================

    /**
     * 返回本次可升级到的等级；不满足条件返回 null。每次最多升一级。
     */
    public static Integer eligibleUpgradeTarget(
            int currentLevel,
            MerchantEvaluationStats stats) {

        if (stats == null
                || stats.getValidReviewCount() < MIN_VALID_REVIEWS_FOR_UPGRADE) {
            return null;
        }

        int targetLevel = currentLevel + 1;

        if (targetLevel > 5) {
            return null;
        }

        BigDecimal satisfactionThreshold = UPGRADE_SATISFACTION.get(targetLevel);
        BigDecimal amountThreshold = UPGRADE_AMOUNT.get(targetLevel);
        int orderThreshold = UPGRADE_ORDERS.get(targetLevel);

        if (stats.getSatisfactionRate() == null
                || stats.getSatisfactionRate().compareTo(satisfactionThreshold) < 0) {
            return null;
        }

        if (stats.getSettledAmount() == null
                || stats.getSettledAmount().compareTo(amountThreshold) < 0) {
            return null;
        }

        if (stats.getCompletedOrderCount() < orderThreshold) {
            return null;
        }

        return targetLevel;
    }

    /**
     * 本次评估是否出现降级风险。有效评价少于 10 条时不按满意度判断，
     * 但仍按交易额判断。
     */
    public static boolean hasDowngradeRisk(
            int currentLevel,
            MerchantEvaluationStats stats) {

        if (stats == null) {
            return false;
        }

        boolean satisfactionRisk = stats.getValidReviewCount()
                >= MIN_VALID_REVIEWS_FOR_UPGRADE
                && stats.getSatisfactionRate() != null
                && stats.getSatisfactionRate()
                .compareTo(DOWNGRADE_SATISFACTION) < 0;

        boolean amountRisk = false;

        BigDecimal currentThreshold = UPGRADE_AMOUNT.get(currentLevel);

        if (currentThreshold != null && stats.getSettledAmount() != null) {
            BigDecimal amountFloor = currentThreshold
                    .multiply(DOWNGRADE_AMOUNT_RATIO)
                    .setScale(2, RoundingMode.HALF_UP);

            amountRisk = stats.getSettledAmount().compareTo(amountFloor) < 0;
        }

        return satisfactionRisk || amountRisk;
    }

    // ==================== 统计 ====================

    /**
     * 计算商家评估时点前连续 12 个月的统计指标。
     */
    public MerchantEvaluationStats computeStats(
            Long merchantId,
            LocalDateTime now) {

        if (merchantId == null) {
            throw new IllegalArgumentException("商家ID不能为空");
        }

        LocalDateTime start = now.minusMonths(12);

        MerchantEvaluationStats reviewStats =
                statsMapper.selectReviewStats(merchantId, start, now);

        MerchantEvaluationStats settlementStats =
                statsMapper.selectSettlementStats(merchantId, start, now);

        MerchantEvaluationStats result = new MerchantEvaluationStats();

        int validCount = reviewStats == null
                ? 0
                : reviewStats.getValidReviewCount();

        result.setValidReviewCount(validCount);

        if (reviewStats != null && reviewStats.getAverageRating() != null) {
            result.setAverageRating(reviewStats.getAverageRating());

            result.setSatisfactionRate(
                    reviewStats.getAverageRating()
                            .multiply(BigDecimal.valueOf(100))
                            .divide(new BigDecimal("5"), 2, RoundingMode.HALF_UP)
            );
        }

        result.setSettledAmount(settlementStats == null
                || settlementStats.getSettledAmount() == null
                ? BigDecimal.ZERO
                : settlementStats.getSettledAmount());

        result.setCompletedOrderCount(settlementStats == null
                ? 0
                : settlementStats.getCompletedOrderCount());

        return result;
    }

    // ==================== 月度评估 ====================

    /**
     * 评估单个商家。每个商家调用独立事务，失败整体回滚，便于任务重试。
     */
    @Transactional(rollbackFor = Exception.class)
    public EvaluationOutcome evaluateMerchant(
            Long merchantId,
            String period,
            LocalDateTime now) {

        if (merchantId == null) {
            throw new IllegalArgumentException("商家ID不能为空");
        }

        if (period == null || !period.matches("\\d{4}-\\d{2}")) {
            throw new IllegalArgumentException("评估周期格式应为 yyyy-MM");
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new IllegalArgumentException("商家不存在");
        }

        if (!"APPROVED".equals(merchant.getAuditStatus())) {
            return EvaluationOutcome.NONE;
        }

        // 幂等：同一商家同一周期已处理则直接跳过
        if (evaluationMapper.selectByMerchantAndPeriod(merchantId, period) != null) {
            return EvaluationOutcome.ALREADY_PROCESSED;
        }

        MerchantEvaluationStats stats = computeStats(merchantId, now);

        int oldLevel = merchant.getLevel() == null ? 1 : merchant.getLevel();
        BigDecimal oldFeeRate = merchant.getFeeRate() == null
                ? MerchantService.feeRateForLevel(oldLevel)
                : merchant.getFeeRate();

        Protection protection = resolveProtection(merchant, now);

        if (protection != null) {
            String reason = "保护期内跳过自动调级：" + protection.description
                    + "；近12个月有效评价 " + stats.getValidReviewCount()
                    + " 条，已结算交易额 " + stats.getSettledAmount()
                    + " 元，完成订单 " + stats.getCompletedOrderCount() + " 单";

            saveEvaluation(merchantId, period, now, stats, false, 0,
                    ACTION_PROTECTED, oldLevel, oldLevel,
                    oldFeeRate, MerchantService.feeRateForLevel(oldLevel),
                    reason);

            return EvaluationOutcome.SKIP_PROTECTED;
        }

        MerchantLevelEvaluation previous =
                evaluationMapper.selectLatestBefore(merchantId, period);

        int previousStreak = previous != null
                && Boolean.TRUE.equals(previous.getRiskFlag())
                ? previous.getRiskStreak() == null ? 0 : previous.getRiskStreak()
                : 0;

        boolean risk = hasDowngradeRisk(oldLevel, stats);
        int riskStreak = risk ? previousStreak + 1 : 0;

        Integer upgradeTarget = eligibleUpgradeTarget(oldLevel, stats);

        int newLevel = oldLevel;
        int storedStreak = riskStreak;
        String action = ACTION_NONE;
        String reason;

        if (upgradeTarget != null) {

            newLevel = upgradeTarget;
            action = ACTION_UPGRADE;
            reason = "自动升级：近12个月满意度 "
                    + stats.getSatisfactionRate() + "%（有效评价 "
                    + stats.getValidReviewCount() + " 条），已结算交易额 "
                    + stats.getSettledAmount() + " 元，完成订单 "
                    + stats.getCompletedOrderCount() + " 单，满足 "
                    + newLevel + " 级升级门槛";

        } else if (risk && riskStreak >= 2 && oldLevel > 1) {

            newLevel = oldLevel - 1;
            action = ACTION_DOWNGRADE;
            // 降级执行后连续风险计数归零，下次需重新累计两次
            storedStreak = 0;
            reason = "自动降级：连续 " + riskStreak + " 次月度评估出现降级风险（满意度 "
                    + formatSatisfaction(stats) + "，已结算交易额 "
                    + stats.getSettledAmount() + " 元，完成订单 "
                    + stats.getCompletedOrderCount() + " 单），由 "
                    + oldLevel + " 级降为 " + newLevel + " 级";

        } else if (risk) {

            reason = "本次出现降级风险（连续 " + riskStreak
                    + " 次），未达连续两次门槛：满意度 "
                    + formatSatisfaction(stats) + "，已结算交易额 "
                    + stats.getSettledAmount() + " 元，完成订单 "
                    + stats.getCompletedOrderCount() + " 单";

        } else {

            reason = "未满足升降级条件：满意度 "
                    + formatSatisfaction(stats) + "，有效评价 "
                    + stats.getValidReviewCount() + " 条，已结算交易额 "
                    + stats.getSettledAmount() + " 元，完成订单 "
                    + stats.getCompletedOrderCount() + " 单";
        }

        BigDecimal newFeeRate = MerchantService.feeRateForLevel(newLevel);

        if (newLevel != oldLevel) {

            merchant.setLevel(newLevel);
            merchant.setFeeRate(newFeeRate);
            merchantMapper.updateById(merchant);

            MerchantLevelHistory history = new MerchantLevelHistory();
            history.setMerchantId(merchantId);
            history.setOldLevel(oldLevel);
            history.setNewLevel(newLevel);
            history.setOldFeeRate(oldFeeRate);
            history.setNewFeeRate(newFeeRate);
            history.setOperatorId(null);
            history.setChangeType("AUTO");
            history.setEvaluationPeriod(period);
            history.setReason(truncate(reason, 255));
            history.setCreatedAt(now);

            historyMapper.insert(history);
        }

        saveEvaluation(merchantId, period, now, stats, risk, storedStreak,
                action, oldLevel, newLevel, oldFeeRate, newFeeRate, reason);

        if (ACTION_UPGRADE.equals(action)) {
            return EvaluationOutcome.UPGRADE;
        }

        if (ACTION_DOWNGRADE.equals(action)) {
            return EvaluationOutcome.DOWNGRADE;
        }

        return EvaluationOutcome.NONE;
    }

    // ==================== 管理员查看 ====================

    public AdminMerchantEvaluationResponse getEvaluationSummary(
            String authorization,
            Long merchantId) {

        adminService.requireAdmin(authorization);

        if (merchantId == null) {
            throw new IllegalArgumentException("商家ID不能为空");
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new IllegalArgumentException("商家不存在");
        }

        LocalDateTime now = LocalDateTime.now();

        MerchantEvaluationStats stats = computeStats(merchantId, now);
        Protection protection = resolveProtection(merchant, now);
        MerchantLevelEvaluation latest =
                evaluationMapper.selectLatest(merchantId);

        AdminMerchantEvaluationResponse response =
                new AdminMerchantEvaluationResponse();

        response.setMerchantId(merchantId);
        response.setShopName(merchant.getShopName());
        response.setAuditStatus(merchant.getAuditStatus());
        response.setLevel(merchant.getLevel());
        response.setFeeRate(merchant.getFeeRate());
        response.setCreatedAt(merchant.getCreatedAt());

        response.setValidReviewCount(stats.getValidReviewCount());
        response.setAverageRating(stats.getAverageRating());
        response.setSatisfactionRate(stats.getSatisfactionRate());
        response.setSettledAmount(stats.getSettledAmount());
        response.setCompletedOrderCount(stats.getCompletedOrderCount());

        response.setProtectedNow(protection != null);

        if (protection != null) {
            response.setProtectionType(protection.type);
            response.setProtectionUntil(protection.until);
        }

        if (latest != null) {
            response.setLastEvaluatedAt(latest.getEvaluatedAt());
            response.setLastEvaluationPeriod(latest.getPeriod());
            response.setLastEvaluationAction(latest.getAction());
            response.setLastEvaluationReason(latest.getReason());
            response.setLastRiskFlag(latest.getRiskFlag());
            response.setLastRiskStreak(latest.getRiskStreak());
        }

        return response;
    }

    // ==================== 内部辅助 ====================

    private void saveEvaluation(
            Long merchantId,
            String period,
            LocalDateTime now,
            MerchantEvaluationStats stats,
            boolean risk,
            int riskStreak,
            String action,
            int oldLevel,
            int newLevel,
            BigDecimal oldFeeRate,
            BigDecimal newFeeRate,
            String reason) {

        MerchantLevelEvaluation evaluation = new MerchantLevelEvaluation();
        evaluation.setMerchantId(merchantId);
        evaluation.setPeriod(period);
        evaluation.setEvaluatedAt(now);
        evaluation.setValidReviewCount(stats.getValidReviewCount());
        evaluation.setAverageRating(stats.getAverageRating());
        evaluation.setSatisfactionRate(stats.getSatisfactionRate());
        evaluation.setSettledAmount(stats.getSettledAmount());
        evaluation.setCompletedOrderCount(stats.getCompletedOrderCount());
        evaluation.setRiskFlag(risk);
        evaluation.setRiskStreak(riskStreak);
        evaluation.setAction(action);
        evaluation.setOldLevel(oldLevel);
        evaluation.setNewLevel(newLevel);
        evaluation.setOldFeeRate(oldFeeRate);
        evaluation.setNewFeeRate(newFeeRate);
        evaluation.setReason(truncate(reason, 500));
        evaluation.setCreatedAt(now);

        evaluationMapper.insert(evaluation);
    }

    private Protection resolveProtection(Merchant merchant, LocalDateTime now) {

        if (merchant.getCreatedAt() != null) {
            LocalDateTime newMerchantUntil = merchant.getCreatedAt()
                    .plusDays(NEW_MERCHANT_PROTECTION_DAYS);

            if (now.isBefore(newMerchantUntil)) {
                return new Protection(
                        "NEW_MERCHANT",
                        newMerchantUntil,
                        "新商家入驻未满90天，保护期至 " + newMerchantUntil.toLocalDate()
                );
            }
        }

        LocalDateTime lastManualChange =
                historyMapper.selectLastManualChangeAt(merchant.getId());

        if (lastManualChange != null) {
            LocalDateTime manualUntil = lastManualChange
                    .plusDays(MANUAL_PROTECTION_DAYS);

            if (now.isBefore(manualUntil)) {
                return new Protection(
                        "MANUAL_CHANGE",
                        manualUntil,
                        "管理员手动调级后未满90天，保护期至 "
                                + manualUntil.toLocalDate()
                );
            }
        }

        return null;
    }

    private String formatSatisfaction(MerchantEvaluationStats stats) {

        return stats.getSatisfactionRate() == null
                ? "无有效评价"
                : stats.getSatisfactionRate() + "%";
    }

    private String truncate(String value, int maxLength) {

        if (value == null || value.length() <= maxLength) {
            return value;
        }

        return value.substring(0, maxLength);
    }

    private static final class Protection {

        private final String type;
        private final LocalDateTime until;
        private final String description;

        private Protection(String type, LocalDateTime until, String description) {
            this.type = type;
            this.until = until;
            this.description = description;
        }
    }
}
