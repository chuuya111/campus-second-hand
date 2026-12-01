
package com.campus.backend.service;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 商家子订单结算
 * 必须在调用方事务中执行，与确认收货共用同一事务
 */
@Service
public class SettlementService {

    // 平台中间账户固定使用 ID=1 的记录
    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    private static final String AUDIT_APPROVED = "APPROVED";

    private static final String SETTLEMENT_STATUS_SETTLED = "SETTLED";

    private static final String WALLET_RECORD_TYPE_MERCHANT_INCOME =
            "MERCHANT_INCOME";

    private static final String PLATFORM_FLOW_TYPE_MERCHANT_SETTLEMENT =
            "MERCHANT_SETTLEMENT";

    private static final String BUSINESS_NO_PREFIX = "MERCHANT-INCOME-";

    private final MerchantOrderMapper merchantOrderMapper;
    private final MerchantMapper merchantMapper;
    private final OrderItemMapper orderItemMapper;
    private final SettlementRecordMapper settlementRecordMapper;
    private final WalletRecordMapper walletRecordMapper;
    private final WalletMapper walletMapper;
    private final PlatformAccountMapper platformAccountMapper;
    private final PlatformFlowMapper platformFlowMapper;
    private final WalletService walletService;
    private final OrderService orderService;
    private final PlatformReserveService platformReserveService;

    public SettlementService(
            MerchantOrderMapper merchantOrderMapper,
            MerchantMapper merchantMapper,
            OrderItemMapper orderItemMapper,
            SettlementRecordMapper settlementRecordMapper,
            WalletRecordMapper walletRecordMapper,
            WalletMapper walletMapper,
            PlatformAccountMapper platformAccountMapper,
            PlatformFlowMapper platformFlowMapper,
            WalletService walletService,
            OrderService orderService,
            PlatformReserveService platformReserveService) {

        this.merchantOrderMapper = merchantOrderMapper;
        this.merchantMapper = merchantMapper;
        this.orderItemMapper = orderItemMapper;
        this.settlementRecordMapper = settlementRecordMapper;
        this.walletRecordMapper = walletRecordMapper;
        this.walletMapper = walletMapper;
        this.platformAccountMapper = platformAccountMapper;
        this.platformFlowMapper = platformFlowMapper;
        this.walletService = walletService;
        this.orderService = orderService;
        this.platformReserveService = platformReserveService;
    }

    /**
     * 结算一个商家子订单（确认收货触发，与调用方共用同一事务）
     *
     * <p>锁顺序：订单明细（ID 升序）→ 商家钱包 → 平台账户 → 补贴台账。
     * 主订单与商家子订单已由调用方在进入本方法前锁定。</p>
     *
     * <p>迁移前（LEGACY）：保持原有行为，只扣减平台现金余额，不访问新增列/新表。<br>
     * 迁移完整（READY）：扣减现金 {@code S_i}、释放托管 {@code C_i}、释放准备金
     * {@code D_i}，并写入结算快照。<br>
     * 部分迁移（PARTIAL_OR_INVALID）：直接拒绝，不产生任何写入。</p>
     *
     * <p>任何异常向上抛出，由调用方事务整体回滚。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void settleMerchantOrder(Long merchantOrderId) {

        if (merchantOrderId == null) {
            throw new IllegalArgumentException("商家订单ID不能为空");
        }

        // 与支付共用同一迁移状态判定，禁止复制另一套探测规则
        OrderService.MigrationState migrationState = orderService.getMigrationState();

        if (migrationState == OrderService.MigrationState.PARTIAL_OR_INVALID) {
            throw new BusinessException(
                    "数据库积分迁移状态异常：请管理员检查并完成迁移后重启应用");
        }

        boolean migrated = migrationState == OrderService.MigrationState.READY;

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(merchantOrderId);

        if (merchantOrder == null) {
            throw new IllegalArgumentException("商家订单不存在，无法结算");
        }

        Long merchantId = merchantOrder.getMerchantId();

        if (merchantId == null) {
            throw new IllegalArgumentException("商家订单缺少商家信息，无法结算");
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new IllegalArgumentException("商家不存在，无法结算");
        }

        if (!AUDIT_APPROVED.equals(merchant.getAuditStatus())) {
            throw new IllegalArgumentException("商家资质未通过审核，无法结算");
        }

        if (merchant.getUserId() == null) {
            throw new IllegalArgumentException("商家未绑定用户，无法结算");
        }

        BigDecimal feeRate = merchant.getFeeRate();

        if (feeRate == null) {
            throw new IllegalArgumentException("商家费率缺失，无法结算");
        }

        if (feeRate.compareTo(BigDecimal.ZERO) < 0
                || feeRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("商家费率异常，无法结算");
        }

        // 重复结算幂等：同一子订单已有结算记录则直接返回，不重复扣款/发放/释放
        if (settlementRecordMapper.countByMerchantOrderId(merchantOrderId) > 0) {
            return;
        }

        // 明细按 ID 升序加锁，与支付/退款全局锁顺序一致
        List<OrderItem> orderItems = orderItemMapper.selectByMerchantOrderIdsForUpdate(
                Collections.singletonList(merchantOrderId)
        );

        if (orderItems.isEmpty()) {
            throw new IllegalArgumentException("商家订单没有商品明细，无法结算");
        }

        BigDecimal totalItemAmount = BigDecimal.ZERO;
        BigDecimal totalSellerAmount = BigDecimal.ZERO;
        BigDecimal totalCashPayAmount = BigDecimal.ZERO;

        List<ItemSettlement> settlements = new ArrayList<>();

        for (OrderItem orderItem : orderItems) {

            validateOrderItem(orderItem);

            totalItemAmount = totalItemAmount.add(orderItem.getAmount());

            BigDecimal discountAmount = BigDecimal.ZERO;
            BigDecimal cashPayAmount = orderItem.getAmount();

            if (migrated) {
                discountAmount = orderItem.getPointsDiscountAmount();
                cashPayAmount = orderItem.getCashPayAmount();

                if (discountAmount == null || cashPayAmount == null) {
                    throw new BusinessException("订单明细缺少现金或积分抵扣快照，禁止结算");
                }

                if (discountAmount.compareTo(BigDecimal.ZERO) < 0
                        || cashPayAmount.compareTo(BigDecimal.ZERO) < 0
                        || cashPayAmount.add(discountAmount)
                                .compareTo(orderItem.getAmount()) != 0) {
                    throw new BusinessException("订单明细现金与积分抵扣快照不一致，禁止结算");
                }
            }

            BigDecimal feeAmount = calculateFeeAmount(orderItem, feeRate);
            BigDecimal sellerAmount = orderItem.getAmount().subtract(feeAmount);

            settlements.add(new ItemSettlement(
                    orderItem,
                    sellerAmount,
                    feeAmount,
                    cashPayAmount,
                    discountAmount
            ));

            totalSellerAmount = totalSellerAmount.add(sellerAmount);
            totalCashPayAmount = totalCashPayAmount.add(cashPayAmount);
        }

        if (merchantOrder.getTotalAmount() == null
                || totalItemAmount.compareTo(merchantOrder.getTotalAmount()) != 0) {
            throw new IllegalArgumentException("商品金额与子订单金额不一致，无法结算");
        }

        // 先锁商家钱包，再锁平台账户，统一锁序避免死锁
        Wallet merchantWallet = walletService.lockWallet(merchant.getUserId());

        PlatformAccount platformAccount =
                platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID);

        if (platformAccount == null) {
            throw new IllegalArgumentException("平台账户不存在，无法结算");
        }

        BigDecimal balanceBefore = platformAccount.getBalance() == null
                ? BigDecimal.ZERO
                : platformAccount.getBalance();

        if (migrated) {

            // 现金扣减与托管释放一次原子完成；reserved 由准备金服务按明细扣减，
            // 此处不得再次扣减，避免同一笔准备金被重复释放
            int released = platformAccountMapper.settleRelease(
                    PLATFORM_ACCOUNT_ID,
                    totalSellerAmount,
                    totalCashPayAmount
            );

            if (released != 1) {
                throw new BusinessException(
                        "平台账户结算释放失败：现金余额或托管现金不足");
            }
        } else {

            int deducted = platformAccountMapper.deductBalance(
                    PLATFORM_ACCOUNT_ID,
                    totalSellerAmount
            );

            if (deducted != 1) {
                throw new IllegalArgumentException("平台账户余额不足，结算失败");
            }
        }

        BigDecimal balanceAfter = balanceBefore.subtract(totalSellerAmount);

        LocalDateTime now = LocalDateTime.now();
        List<SettlementRecord> settlementRecords = new ArrayList<>(settlements.size());

        for (ItemSettlement itemSettlement : settlements) {

            OrderItem orderItem = itemSettlement.getOrderItem();

            SettlementRecord settlementRecord = new SettlementRecord();

            settlementRecord.setOrderItemId(orderItem.getId());
            settlementRecord.setMerchantId(merchantId);
            settlementRecord.setTotalAmount(orderItem.getAmount());
            settlementRecord.setFeeRate(feeRate);
            settlementRecord.setFeeAmount(itemSettlement.getFeeAmount());
            settlementRecord.setSellerAmount(itemSettlement.getSellerAmount());
            settlementRecord.setStatus(SETTLEMENT_STATUS_SETTLED);
            settlementRecord.setSettledAt(now);

            // 迁移后写入现金与积分抵扣快照；迁移前保持 null，不引用新增列
            if (migrated) {
                settlementRecord.setPointsDiscountAmount(itemSettlement.getDiscountAmount());
                settlementRecord.setCashPayAmount(itemSettlement.getCashPayAmount());
            }

            // created_at 使用数据库默认值，不人为赋值
            settlementRecordMapper.insert(settlementRecord);

            settlementRecords.add(settlementRecord);
        }

        // 平台流水按 order_item.id 升序逐笔记录，保证余额连续
        // 现金流水只记录 -S_i；held/reserved 变化不属于现金收支
        BigDecimal runningBalance = balanceBefore;

        for (SettlementRecord settlementRecord : settlementRecords) {

            BigDecimal amount = settlementRecord.getSellerAmount().negate();
            BigDecimal flowBefore = runningBalance;
            BigDecimal flowAfter = flowBefore.add(amount);

            PlatformFlow platformFlow = new PlatformFlow();

            platformFlow.setPlatformAccountId(PLATFORM_ACCOUNT_ID);
            platformFlow.setOrderId(merchantOrder.getOrderId());
            platformFlow.setSettlementRecordId(settlementRecord.getId());
            platformFlow.setAmount(amount);
            platformFlow.setRecordType(PLATFORM_FLOW_TYPE_MERCHANT_SETTLEMENT);
            platformFlow.setBalanceBefore(flowBefore);
            platformFlow.setBalanceAfter(flowAfter);
            platformFlow.setDescription(
                    "商家结算出账：" + merchantOrder.getSubOrderNo()
                            + "，商品明细ID " + settlementRecord.getOrderItemId()
            );

            platformFlowMapper.insert(platformFlow);

            runningBalance = flowAfter;
        }

        if (runningBalance.compareTo(balanceAfter) != 0) {
            throw new IllegalArgumentException("平台流水余额不一致，结算失败");
        }

        // 补贴台账释放：平台账户之后、同事务内；零抵扣明细不创建也不释放
        if (migrated) {

            for (int index = 0; index < settlements.size(); index++) {

                ItemSettlement itemSettlement = settlements.get(index);

                if (itemSettlement.getDiscountAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }

                platformReserveService.releasePointsSubsidy(
                        itemSettlement.getOrderItem().getId(),
                        settlementRecords.get(index).getId(),
                        itemSettlement.getDiscountAmount()
                );
            }
        }

        int added = walletMapper.addBalance(
                merchantWallet.getId(),
                merchant.getUserId(),
                totalSellerAmount
        );

        if (added != 1) {
            throw new IllegalArgumentException("商家钱包入账失败，结算失败");
        }

        WalletRecord walletRecord = new WalletRecord();

        walletRecord.setUserId(merchant.getUserId());
        walletRecord.setOrderId(merchantOrder.getOrderId());
        walletRecord.setAmount(totalSellerAmount);
        walletRecord.setRecordType(WALLET_RECORD_TYPE_MERCHANT_INCOME);
        walletRecord.setBusinessNo(
                BUSINESS_NO_PREFIX + merchantOrderId
        );
        walletRecord.setDescription(
                "商家订单结算收入，子订单号：" + merchantOrder.getSubOrderNo()
        );

        walletRecordMapper.insert(walletRecord);
    }

    /**
     * 校验订单明细金额快照
     */
    private void validateOrderItem(OrderItem orderItem) {

        if (orderItem.getPrice() == null
                || orderItem.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("商品成交单价异常，无法结算");
        }

        if (orderItem.getQuantity() == null || orderItem.getQuantity() <= 0) {
            throw new IllegalArgumentException("商品数量异常，无法结算");
        }

        if (orderItem.getAmount() == null
                || orderItem.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("商品金额异常，无法结算");
        }

        BigDecimal expectedAmount = orderItem.getPrice()
                .multiply(BigDecimal.valueOf(orderItem.getQuantity()))
                .setScale(2, RoundingMode.HALF_UP);

        if (expectedAmount.compareTo(orderItem.getAmount()) != 0) {
            throw new IllegalArgumentException("商品金额与单价数量不一致，无法结算");
        }
    }

    private BigDecimal calculateFeeAmount(
            OrderItem orderItem,
            BigDecimal feeRate) {

        return orderItem.getAmount()
                .multiply(feeRate)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 单条明细的结算计算结果快照。
     */
    private static final class ItemSettlement {

        private final OrderItem orderItem;
        private final BigDecimal sellerAmount;
        private final BigDecimal feeAmount;
        private final BigDecimal cashPayAmount;
        private final BigDecimal discountAmount;

        private ItemSettlement(
                OrderItem orderItem,
                BigDecimal sellerAmount,
                BigDecimal feeAmount,
                BigDecimal cashPayAmount,
                BigDecimal discountAmount) {

            this.orderItem = orderItem;
            this.sellerAmount = sellerAmount;
            this.feeAmount = feeAmount;
            this.cashPayAmount = cashPayAmount;
            this.discountAmount = discountAmount;
        }

        private OrderItem getOrderItem() {
            return orderItem;
        }

        private BigDecimal getSellerAmount() {
            return sellerAmount;
        }

        private BigDecimal getFeeAmount() {
            return feeAmount;
        }

        private BigDecimal getCashPayAmount() {
            return cashPayAmount;
        }

        private BigDecimal getDiscountAmount() {
            return discountAmount;
        }
    }
}
