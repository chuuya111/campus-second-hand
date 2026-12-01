package com.campus.backend.service;

import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PointsSubsidyRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PointsSubsidyRecordMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 平台积分补贴准备金基础服务。
 *
 * <p>本批次只建立准备金查询、原子预留、原子释放与对账能力，不接入支付、
 * 结算、退款等现有业务链路。</p>
 *
 * <p>金额口径：free_amount = balance - held_amount - reserved_amount。</p>
 *
 * <p><b>职责边界（2026-11-26 批次2第一批拆分）：本服务只负责
 * {@code platform_account.reserved_amount} 与 {@code points_subsidy_record} 台账，
 * 不得修改 {@code balance}，不得修改 {@code held_amount}。</b>
 * 平台现金入账、托管增加与现金流水由支付流程负责；商家结算现金扣减、托管释放
 * 与现金流水由结算流程负责；退款现金与商家款冲正由退款流程负责。</p>
 *
 * <p>预留与释放必须同时满足两件事：</p>
 * <ol>
 *   <li>平台账户 {@code reserved_amount} 的原子增减（条件不足则失败）；</li>
 *   <li>points_subsidy_record 台账新增 RESERVED 记录或由 RESERVED 条件更新为 RELEASED。</li>
 * </ol>
 * <p>两者在同一事务内完成，保证
 * {@code reserved_amount = SUM(points_subsidy_record.reserve_amount WHERE reserve_status='RESERVED')}。</p>
 *
 * <p>所有预留/释放都先锁 platform_account 行。平台账户行锁是唯一串行点，
 * 因此同一明细的重复请求、并发请求都会在锁内重新读取台账后再决定是否执行资金变更。</p>
 */
@Service
public class PlatformReserveService {

    /**
     * 与现有 OrderService / SettlementService / ReturnService 保持一致
     */
    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    private static final String RESERVE_STATUS_RESERVED = "RESERVED";

    private static final String RESERVE_STATUS_RELEASED = "RELEASED";

    private static final String SUBSIDY_STATUS_ACCRUED = "ACCRUED";

    private static final String SUBSIDY_STATUS_SETTLED = "SETTLED";

    private final PlatformAccountMapper platformAccountMapper;

    private final PointsSubsidyRecordMapper pointsSubsidyRecordMapper;

    public PlatformReserveService(
            PlatformAccountMapper platformAccountMapper,
            PointsSubsidyRecordMapper pointsSubsidyRecordMapper) {

        this.platformAccountMapper = platformAccountMapper;
        this.pointsSubsidyRecordMapper = pointsSubsidyRecordMapper;
    }

    /**
     * 查询平台账户（不加锁）
     */
    public PlatformAccount getAccount() {

        PlatformAccount account = platformAccountMapper.selectByIdIncludingReserve(PLATFORM_ACCOUNT_ID);

        if (account == null) {
            throw new BusinessException("平台账户不存在");
        }

        return account;
    }

    /**
     * 锁定平台账户行，供后续同事务资金操作使用
     */
    @Transactional(rollbackFor = Exception.class)
    public PlatformAccount lockAccount() {

        PlatformAccount account = platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID);

        if (account == null) {
            throw new BusinessException("平台账户不存在");
        }

        return account;
    }

    /**
     * 当前平台账户可用金额 = balance - held_amount - reserved_amount
     */
    public BigDecimal getFreeAmount() {

        return calculateFreeAmount(getAccount());
    }

    /**
     * 当前托管现金
     */
    public BigDecimal getHeldAmount() {

        return nullToZero(getAccount().getHeldAmount());
    }

    /**
     * 当前已预留准备金
     */
    public BigDecimal getReservedAmount() {

        return nullToZero(getAccount().getReservedAmount());
    }

    /**
     * 准备金台账合计（points_subsidy_record 中 RESERVED）
     */
    public BigDecimal getReservedLedgerTotal() {

        BigDecimal total = pointsSubsidyRecordMapper.sumReservedAmount();

        return total == null ? BigDecimal.ZERO : total;
    }

    /**
     * 准备金台账与账户 fields 是否一致
     */
    public boolean isReservedReconciled() {

        return getReservedAmount().compareTo(getReservedLedgerTotal()) == 0;
    }

    /**
     * 原子预留积分补贴准备金，并写入 points_subsidy_record 的 RESERVED 台账。
     *
     * <p><b>只修改 {@code reserved_amount}，不修改 {@code balance} 与
     * {@code held_amount}。</b>买家现金入账与托管增加由支付流程负责。</p>
     *
     * <p>幂等规则：</p>
     * <ul>
     *   <li>同一 orderItemId 已存在 RESERVED 且金额/关联信息一致：直接返回，不重复变更金额；</li>
     *   <li>已存在但金额或关联信息不一致：抛异常，不修改任何金额；</li>
     *   <li>已存在且已 RELEASED：拒绝重复预留。</li>
     * </ul>
     *
     * @param orderId         主订单ID
     * @param merchantOrderId 子订单ID
     * @param orderItemId     订单明细ID，台账唯一键
     * @param merchantId      商家ID
     * @param pointsUsed      该明细分摊积分，必须大于 0
     * @param discount        该明细积分抵扣金额，必须大于 0
     */
    @Transactional(rollbackFor = Exception.class)
    public PlatformAccount reservePointsSubsidy(
            Long orderId,
            Long merchantOrderId,
            Long orderItemId,
            Long merchantId,
            Integer pointsUsed,
            BigDecimal discount) {

        validateRequiredId(orderId, "主订单ID");
        validateRequiredId(merchantOrderId, "子订单ID");
        validateRequiredId(orderItemId, "订单明细ID");
        validateRequiredId(merchantId, "商家ID");

        if (pointsUsed == null || pointsUsed <= 0) {
            throw new IllegalArgumentException("积分抵扣明细的积分数量必须大于0");
        }

        validatePositiveAmount(discount, "积分抵扣金额");

        // 平台账户行锁是预留/释放的唯一串行点
        lockAccount();

        PointsSubsidyRecord existing =
                pointsSubsidyRecordMapper.selectByOrderItemIdForUpdate(orderItemId);

        if (existing != null) {
            return handleExistingReservation(
                    existing,
                    orderId,
                    merchantOrderId,
                    orderItemId,
                    merchantId,
                    pointsUsed,
                    discount
            );
        }

        int updated = platformAccountMapper.reservePointsSubsidy(
                PLATFORM_ACCOUNT_ID,
                discount
        );

        if (updated != 1) {
            throw new BusinessException("平台积分补贴准备金不足，无法使用积分抵扣");
        }

        PointsSubsidyRecord record = new PointsSubsidyRecord();
        record.setOrderId(orderId);
        record.setMerchantOrderId(merchantOrderId);
        record.setOrderItemId(orderItemId);
        record.setMerchantId(merchantId);
        record.setPointsUsed(pointsUsed);
        record.setSubsidyAmount(discount);
        record.setStatus(SUBSIDY_STATUS_ACCRUED);
        record.setReserveAmount(discount);
        record.setReserveStatus(RESERVE_STATUS_RESERVED);
        record.setReservedAt(LocalDateTime.now());
        record.setCreatedAt(LocalDateTime.now());

        try {
            pointsSubsidyRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 账户更新已发生，必须抛出运行时异常让整个事务回滚，禁止只吞掉唯一键冲突
            throw new BusinessException("补贴台账已存在，禁止重复预留准备金");
        }

        return getAccount();
    }

    /**
     * 同一明细已存在台账时的幂等判定。
     */
    private PlatformAccount handleExistingReservation(
            PointsSubsidyRecord existing,
            Long orderId,
            Long merchantOrderId,
            Long orderItemId,
            Long merchantId,
            Integer pointsUsed,
            BigDecimal discount) {

        if (RESERVE_STATUS_RELEASED.equals(existing.getReserveStatus())) {
            throw new BusinessException("该明细准备金已释放，不能重复预留");
        }

        if (!RESERVE_STATUS_RESERVED.equals(existing.getReserveStatus())) {
            throw new BusinessException("补贴台账状态异常，无法重复预留");
        }

        boolean sameLinkage =
                Objects.equals(existing.getOrderId(), orderId)
                        && Objects.equals(existing.getMerchantOrderId(), merchantOrderId)
                        && Objects.equals(existing.getOrderItemId(), orderItemId)
                        && Objects.equals(existing.getMerchantId(), merchantId)
                        && Objects.equals(existing.getPointsUsed(), pointsUsed);

        boolean sameReserveAmount = existing.getReserveAmount() != null
                && existing.getReserveAmount().compareTo(discount) == 0;

        boolean sameSubsidyAmount = existing.getSubsidyAmount() != null
                && existing.getSubsidyAmount().compareTo(discount) == 0;

        if (!sameLinkage || !sameReserveAmount || !sameSubsidyAmount) {
            throw new BusinessException("同一明细的补贴台账关联信息或金额不一致");
        }

        // 同一明细重复预留：台账与账户均已生效，直接返回当前账户，不再变更金额
        return getAccount();
    }

    /**
     * 原子释放准备金，同时把 points_subsidy_record 由 RESERVED 更新为 RELEASED。
     *
     * <p><b>只减少 {@code reserved_amount}，不修改 {@code balance} 与
     * {@code held_amount}。</b>商家结算现金扣减、托管释放与现金流水由结算流程负责。</p>
     *
     * <p>只应在确认收货结算事务内调用；本批次不接入现有结算逻辑。</p>
     *
     * <p>幂等规则：</p>
     * <ul>
     *   <li>台账已 RELEASED 且 release_settlement_id 等于本次结算记录：直接返回，不重复释放；</li>
     *   <li>台账已 RELEASED 但属于其他结算记录：拒绝；</li>
     *   <li>discount &gt; 0 但台账不存在：视为数据异常，拒绝释放并回滚；</li>
     *   <li>discount = 0 的零抵扣明细：不创建台账，也不存在准备金释放，
     *       直接返回当前账户，不修改任何账户字段。</li>
     * </ul>
     *
     * @param orderItemId        订单明细ID，用于定位补贴台账
     * @param settlementRecordId 本次结算记录ID，回填 release_settlement_id 与 settlement_record_id
     * @param discount           该明细积分抵扣（准备金释放金额），零抵扣传 0
     */
    @Transactional(rollbackFor = Exception.class)
    public PlatformAccount releasePointsSubsidy(
            Long orderItemId,
            Long settlementRecordId,
            BigDecimal discount) {

        validateRequiredId(orderItemId, "订单明细ID");
        validateRequiredId(settlementRecordId, "结算记录ID");
        validateNonNegativeAmount(discount, "积分抵扣金额");

        // 零抵扣明细按设计不创建补贴台账，也不释放准备金
        if (discount.compareTo(BigDecimal.ZERO) == 0) {
            return getAccount();
        }

        lockAccount();

        PointsSubsidyRecord record =
                pointsSubsidyRecordMapper.selectByOrderItemIdForUpdate(orderItemId);

        if (record == null) {
            throw new BusinessException("补贴台账不存在，禁止无预留释放准备金");
        }

        if (RESERVE_STATUS_RELEASED.equals(record.getReserveStatus())) {
            if (Objects.equals(record.getReleaseSettlementId(), settlementRecordId)) {
                // 同一结算重复释放：台账与账户均已释放，直接返回
                return getAccount();
            }

            throw new BusinessException("该明细准备金已由其他结算记录释放");
        }

        if (!RESERVE_STATUS_RESERVED.equals(record.getReserveStatus())) {
            throw new BusinessException("补贴台账状态异常，无法释放准备金");
        }

        if (record.getReserveAmount() == null
                || record.getReserveAmount().compareTo(discount) != 0) {
            throw new BusinessException("准备金金额与补贴台账不一致，禁止释放");
        }

        int updated = platformAccountMapper.releasePointsSubsidy(
                PLATFORM_ACCOUNT_ID,
                discount
        );

        if (updated != 1) {
            throw new BusinessException("准备金释放失败：准备金余额不足");
        }

        int released = pointsSubsidyRecordMapper.markReleased(record.getId(), settlementRecordId);

        if (released != 1) {
            // 账户已扣减，必须抛出异常让事务回滚，避免账户与台账不一致
            throw new BusinessException("补贴台账释放失败，可能已被并发释放");
        }

        return getAccount();
    }

    /**
     * 计算可用金额；不修改数据库
     */
    public BigDecimal calculateFreeAmount(PlatformAccount account) {

        if (account == null) {
            throw new BusinessException("平台账户不存在");
        }

        return nullToZero(account.getBalance())
                .subtract(nullToZero(account.getHeldAmount()))
                .subtract(nullToZero(account.getReservedAmount()));
    }

    private void validateRequiredId(Long value, String fieldName) {

        if (value == null) {
            throw new IllegalArgumentException(fieldName + "不能为空");
        }
    }

    private void validatePositiveAmount(BigDecimal amount, String fieldName) {

        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(fieldName + "必须大于0");
        }

        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(fieldName + "最多保留两位小数");
        }
    }

    private void validateNonNegativeAmount(BigDecimal amount, String fieldName) {

        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + "不能小于0");
        }

        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(fieldName + "最多保留两位小数");
        }
    }

    private BigDecimal nullToZero(BigDecimal value) {

        return value == null ? BigDecimal.ZERO : value;
    }
}
