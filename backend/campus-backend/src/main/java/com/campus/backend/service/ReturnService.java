package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.ReturnAuditRequest;
import com.campus.backend.dto.ReturnApplyRequest;
import com.campus.backend.dto.ReturnRequestResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.PointsSubsidyRecord;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.PointsSubsidyRecordMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 退货申请与商家审核。
 *
 * <p>处理单位为订单明细（order_item）。申请期限为商家子订单确认收货后 24 小时。
 * 审核通过后按现有支付/结算账务做完整资金冲正：商家退回已结算货款，平台退回
 * 手续费并向买家退款，历史结算记录与历史流水只读不改。</p>
 */
@Service
public class ReturnService {

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_APPROVED = "APPROVED";
    private static final String STATUS_REJECTED = "REJECTED";

    private static final String MERCHANT_ORDER_COMPLETED = "COMPLETED";

    private static final String MERCHANT_AUDIT_APPROVED = "APPROVED";

    private static final String SETTLEMENT_STATUS_SETTLED = "SETTLED";

    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    private static final String WALLET_RECORD_RETURN_REFUND =
            "RETURN_REFUND";
    private static final String WALLET_RECORD_RETURN_CLAWBACK =
            "RETURN_CLAWBACK";
    private static final String PLATFORM_FLOW_RETURN_REFUND =
            "RETURN_REFUND";
    private static final String PLATFORM_FLOW_RETURN_CLAWBACK =
            "RETURN_CLAWBACK";

    private static final long RETURN_WINDOW_HOURS = 24L;

    /** 100 积分抵扣 1 元 */
    private static final int POINTS_PER_YUAN = 100;

    private static final String GRANT_STATUS_NONE = "NONE";
    private static final String GRANT_STATUS_GRANTED = "GRANTED";
    private static final String GRANT_STATUS_SKIPPED = "SKIPPED";
    private static final String GRANT_STATUS_CLAWED_BACK = "CLAWED_BACK";
    private static final String GRANT_STATUS_LEGACY_EXCLUDED = "LEGACY_EXCLUDED";

    private static final String SUBSIDY_STATUS_SETTLED = "SETTLED";
    private static final String SUBSIDY_STATUS_REVERSED = "REVERSED";
    private static final String SUBSIDY_RESERVE_RELEASED = "RELEASED";

    private static final String POINTS_RECORD_RETURN_REFUND = "RETURN_POINTS_REFUND";
    private static final String POINTS_RECORD_RETURN_CLAWBACK = "RETURN_POINTS_CLAWBACK";

    private final ReturnRequestMapper returnRequestMapper;
    private final OrderItemMapper orderItemMapper;
    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderMapper orderMapper;
    private final MerchantMapper merchantMapper;
    private final SettlementRecordMapper settlementRecordMapper;
    private final WalletMapper walletMapper;
    private final WalletRecordMapper walletRecordMapper;
    private final PlatformAccountMapper platformAccountMapper;
    private final PlatformFlowMapper platformFlowMapper;
    private final PointsSubsidyRecordMapper pointsSubsidyRecordMapper;
    private final WalletService walletService;
    private final UserService userService;
    private final PointsAccountService pointsAccountService;
    private final OrderService orderService;
    private final Clock clock;

    public ReturnService(
            ReturnRequestMapper returnRequestMapper,
            OrderItemMapper orderItemMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderMapper orderMapper,
            MerchantMapper merchantMapper,
            SettlementRecordMapper settlementRecordMapper,
            WalletMapper walletMapper,
            WalletRecordMapper walletRecordMapper,
            PlatformAccountMapper platformAccountMapper,
            PlatformFlowMapper platformFlowMapper,
            PointsSubsidyRecordMapper pointsSubsidyRecordMapper,
            WalletService walletService,
            UserService userService,
            PointsAccountService pointsAccountService,
            OrderService orderService,
            Clock clock) {

        this.returnRequestMapper = returnRequestMapper;
        this.orderItemMapper = orderItemMapper;
        this.merchantOrderMapper = merchantOrderMapper;
        this.orderMapper = orderMapper;
        this.merchantMapper = merchantMapper;
        this.settlementRecordMapper = settlementRecordMapper;
        this.walletMapper = walletMapper;
        this.walletRecordMapper = walletRecordMapper;
        this.platformAccountMapper = platformAccountMapper;
        this.platformFlowMapper = platformFlowMapper;
        this.pointsSubsidyRecordMapper = pointsSubsidyRecordMapper;
        this.walletService = walletService;
        this.userService = userService;
        this.pointsAccountService = pointsAccountService;
        this.orderService = orderService;
        this.clock = clock;
    }

    /**
     * 退货申请时间窗口：截止时刻及之前均可申请（含恰好 24 小时）。
     */
    public static boolean isReturnWindowOpen(LocalDateTime now, LocalDateTime deadline) {
        return !now.isAfter(deadline);
    }

    /**
     * 买家申请退货。
     * 锁顺序与确认收货/积分发放一致：主订单 -> 商家子订单 -> 订单明细。
     *
     * <p>与积分发放的互斥由同一 order_item 行锁 + 互不重叠的时间窗口保证：
     * 退货申请只允许在 {@code completed_at + 24h} 之前（严格小于），
     * 积分发放只允许在 {@code completed_at + 24h} 及之后。
     * 两个事务先竞争明细行锁，再在锁内重新判断时间窗口，
     * 因此不会出现“积分已发放且存在有效 PENDING 退款申请”。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public ReturnRequestResponse apply(
            String authorization,
            ReturnApplyRequest request) {

        User buyer = userService.getCurrentUser(authorization);

        if (request == null || request.getOrderItemId() == null) {
            throw new IllegalArgumentException("订单明细ID不能为空");
        }

        String reason = request.getReason() == null
                ? null
                : request.getReason().trim();

        if (reason == null || reason.isEmpty()) {
            throw new IllegalArgumentException("退货原因不能为空");
        }

        if (reason.length() > 1000) {
            throw new IllegalArgumentException("退货原因不能超过1000字");
        }

        OrderItem orderItem = orderItemMapper.selectById(
                request.getOrderItemId()
        );

        if (orderItem == null) {
            throw new IllegalArgumentException("订单明细不存在");
        }

        MerchantOrder merchantOrder = merchantOrderMapper.selectById(
                orderItem.getMerchantOrderId()
        );

        if (merchantOrder == null) {
            throw new IllegalArgumentException("商家子订单不存在");
        }

        // 与确认收货相同：先锁主订单，再锁子订单
        Order order = orderMapper.selectByIdForUpdate(
                merchantOrder.getOrderId()
        );

        if (order == null) {
            throw new IllegalArgumentException("主订单不存在");
        }

        if (!buyer.getId().equals(order.getUserId())) {
            throw new IllegalArgumentException("无权申请该订单退货");
        }

        MerchantOrder locked =
                merchantOrderMapper.selectByIdForUpdate(merchantOrder.getId());

        if (locked == null) {
            throw new IllegalArgumentException("商家子订单不存在");
        }

        if (!MERCHANT_ORDER_COMPLETED.equals(locked.getStatus())) {
            throw new IllegalArgumentException(
                    "当前子订单状态不允许申请退货，仅已确认收货的订单可申请"
            );
        }

        if (locked.getCompletedAt() == null) {
            throw new IllegalArgumentException("子订单缺少确认收货时间，无法申请退货");
        }

        // 锁 3：订单明细，与积分发放共用同一行锁实现互斥
        OrderItem lockedItem = orderItemMapper.selectByIdWithPointsForUpdate(
                orderItem.getId()
        );

        if (lockedItem == null) {
            throw new IllegalArgumentException("订单明细不存在");
        }

        LocalDateTime deadline = locked.getCompletedAt()
                .plusHours(RETURN_WINDOW_HOURS);

        // 截止时间及之前均允许申请（含恰好 24 小时）；严格晚于才拒绝
        if (!isReturnWindowOpen(LocalDateTime.now(clock), deadline)) {
            throw new IllegalArgumentException(
                    "已超过确认收货后24小时的退货申请期限"
            );
        }

        long exists = returnRequestMapper.selectCount(
                new LambdaQueryWrapper<ReturnRequest>()
                        .eq(ReturnRequest::getOrderItemId, lockedItem.getId())
        );

        if (exists > 0) {
            throw new IllegalArgumentException("该订单商品已提交过退货申请");
        }

        ReturnRequest returnRequest = new ReturnRequest();
        returnRequest.setOrderItemId(lockedItem.getId());
        returnRequest.setUserId(buyer.getId());
        returnRequest.setReason(reason);
        returnRequest.setStatus(STATUS_PENDING);
        returnRequest.setCreatedAt(LocalDateTime.now(clock));

        try {
            returnRequestMapper.insert(returnRequest);
        } catch (DuplicateKeyException e) {
            // 唯一约束是并发重复申请的最终防线；抛出业务异常使整个事务回滚
            throw new IllegalArgumentException("该订单商品已提交过退货申请");
        }

        return toResponse(returnRequest, lockedItem, locked, order);
    }

    /**
     * 商家审核退货申请。
     * 通过时在同一事务内完成退款与结算冲正，任一步失败整体回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    public ReturnRequestResponse audit(
            String authorization,
            Long returnId,
            ReturnAuditRequest request) {

        User user = userService.getCurrentUser(authorization);

        Merchant merchant = getApprovedMerchant(user.getId());

        if (returnId == null) {
            throw new IllegalArgumentException("退货申请ID不能为空");
        }

        if (request == null
                || (!STATUS_APPROVED.equals(request.getDecision())
                && !STATUS_REJECTED.equals(request.getDecision()))) {
            throw new IllegalArgumentException(
                    "审核结果只能为 APPROVED 或 REJECTED"
            );
        }

        String remark = request.getRemark() == null
                ? null
                : request.getRemark().trim();

        if (remark != null && remark.length() > 500) {
            throw new IllegalArgumentException("审核备注不能超过500字");
        }

        if (STATUS_REJECTED.equals(request.getDecision())
                && (remark == null || remark.isEmpty())) {
            throw new IllegalArgumentException("拒绝退货时必须填写原因");
        }

        // 迁移三态：PARTIAL 在任何锁与写入之前拒绝，不降级为 LEGACY
        OrderService.MigrationState migrationState = orderService.getMigrationState();

        if (migrationState == OrderService.MigrationState.PARTIAL_OR_INVALID) {
            throw new BusinessException(
                    "数据库积分迁移状态异常：请管理员检查并完成迁移后重启应用"
            );
        }

        boolean migrated = migrationState == OrderService.MigrationState.READY;

        // 无锁读取申请，仅用于解析上级 ID；最终状态在加锁后复核
        ReturnRequest snapshot = returnRequestMapper.selectById(returnId);

        if (snapshot == null) {
            throw new IllegalArgumentException("退货申请不存在");
        }

        if (!STATUS_PENDING.equals(snapshot.getStatus())) {
            throw new IllegalArgumentException("该退货申请已审核，请勿重复操作");
        }

        OrderItem snapshotItem = orderItemMapper.selectById(
                snapshot.getOrderItemId()
        );

        if (snapshotItem == null) {
            throw new IllegalArgumentException("订单明细不存在");
        }

        MerchantOrder snapshotMerchantOrder = merchantOrderMapper.selectById(
                snapshotItem.getMerchantOrderId()
        );

        if (snapshotMerchantOrder == null) {
            throw new IllegalArgumentException("商家子订单不存在");
        }

        // 锁 1：主订单
        Order order = orderMapper.selectByIdForUpdate(
                snapshotMerchantOrder.getOrderId()
        );

        if (order == null) {
            throw new IllegalArgumentException("主订单不存在");
        }

        // 锁 2：子订单
        MerchantOrder locked = merchantOrderMapper.selectByIdForUpdate(
                snapshotMerchantOrder.getId()
        );

        if (locked == null) {
            throw new IllegalArgumentException("商家子订单不存在");
        }

        if (!merchant.getId().equals(locked.getMerchantId())) {
            throw new IllegalArgumentException("无权审核其他店铺的退货申请");
        }

        // 锁 3：订单明细（与积分发放共用同一行锁）
        OrderItem orderItem = orderItemMapper.selectByIdWithPointsForUpdate(
                snapshotItem.getId()
        );

        if (orderItem == null) {
            throw new IllegalArgumentException("订单明细不存在");
        }

        // 锁 4：退款申请，复核仍为 PENDING
        ReturnRequest returnRequest = returnRequestMapper.selectByIdForUpdate(
                returnId
        );

        if (returnRequest == null) {
            throw new IllegalArgumentException("退货申请不存在");
        }

        if (!STATUS_PENDING.equals(returnRequest.getStatus())) {
            throw new IllegalArgumentException("该退货申请已审核，请勿重复操作");
        }

        LocalDateTime auditTime = LocalDateTime.now(clock);

        int updated = returnRequestMapper.auditPending(
                returnRequest.getId(),
                request.getDecision(),
                remark,
                auditTime
        );

        if (updated != 1) {
            throw new IllegalArgumentException("该退货申请已审核，请勿重复操作");
        }

        returnRequest.setStatus(request.getDecision());
        returnRequest.setMerchantRemark(remark);
        returnRequest.setAuditTime(auditTime);

        if (STATUS_APPROVED.equals(request.getDecision())) {
            refundAndReverse(
                    returnRequest,
                    orderItem,
                    locked,
                    order,
                    merchant,
                    migrated
            );

            syncOrderStatus(locked, order);
        }

        return toResponse(returnRequest, orderItem, locked, order);
    }

    /**
     * 买家查看自己的退货申请
     */
    public Map<String, Object> getMyReturns(
            String authorization,
            Integer page,
            Integer size) {

        User buyer = userService.getCurrentUser(authorization);

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        validatePage(pageNo, pageSize);

        long total = returnRequestMapper.selectCount(
                new LambdaQueryWrapper<ReturnRequest>()
                        .eq(ReturnRequest::getUserId, buyer.getId())
        );

        List<ReturnRequest> records = returnRequestMapper.selectList(
                new LambdaQueryWrapper<ReturnRequest>()
                        .eq(ReturnRequest::getUserId, buyer.getId())
                        .orderByDesc(ReturnRequest::getCreatedAt)
                        .orderByDesc(ReturnRequest::getId)
                        .last("LIMIT " + offset(pageNo, pageSize)
                                + ", " + pageSize)
        );

        return pageResult(records, total, pageNo, pageSize);
    }

    /**
     * 商家查看本店铺的退货申请
     */
    public Map<String, Object> getMerchantReturns(
            String authorization,
            String status,
            Integer page,
            Integer size) {

        User user = userService.getCurrentUser(authorization);

        Merchant merchant = getApprovedMerchant(user.getId());

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        validatePage(pageNo, pageSize);

        String statusFilter = status == null ? null : status.trim();

        if (statusFilter != null
                && !statusFilter.isEmpty()
                && !STATUS_PENDING.equals(statusFilter)
                && !STATUS_APPROVED.equals(statusFilter)
                && !STATUS_REJECTED.equals(statusFilter)) {
            throw new IllegalArgumentException(
                    "退货状态只能为 PENDING、APPROVED 或 REJECTED"
            );
        }

        List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getMerchantId, merchant.getId())
        );

        List<Long> merchantOrderIds = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrders) {
            merchantOrderIds.add(merchantOrder.getId());
        }

        if (merchantOrderIds.isEmpty()) {
            return pageResult(new ArrayList<>(), 0, pageNo, pageSize);
        }

        List<OrderItem> orderItems = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .in(OrderItem::getMerchantOrderId, merchantOrderIds)
        );

        List<Long> orderItemIds = new ArrayList<>();

        for (OrderItem orderItem : orderItems) {
            orderItemIds.add(orderItem.getId());
        }

        if (orderItemIds.isEmpty()) {
            return pageResult(new ArrayList<>(), 0, pageNo, pageSize);
        }

        LambdaQueryWrapper<ReturnRequest> wrapper =
                new LambdaQueryWrapper<ReturnRequest>()
                        .in(ReturnRequest::getOrderItemId, orderItemIds);

        if (statusFilter != null && !statusFilter.isEmpty()) {
            wrapper.eq(ReturnRequest::getStatus, statusFilter);
        }

        long total = returnRequestMapper.selectCount(wrapper);

        List<ReturnRequest> records = returnRequestMapper.selectList(
                wrapper.orderByDesc(ReturnRequest::getCreatedAt)
                        .orderByDesc(ReturnRequest::getId)
                        .last("LIMIT " + offset(pageNo, pageSize)
                                + ", " + pageSize)
        );

        return pageResult(records, total, pageNo, pageSize);
    }

    /**
     * 审核通过后的完整资金回退：
     * 商家钱包扣回已结算货款 -> 平台账户收回该款 -> 平台账户向买家退款。
     * 平台净减少手续费，资金守恒。
     */
    private void refundAndReverse(
            ReturnRequest returnRequest,
            OrderItem orderItem,
            MerchantOrder merchantOrder,
            Order order,
            Merchant merchant,
            boolean migrated) {

        SettlementRecord settlement = settlementRecordMapper.selectOne(
                new LambdaQueryWrapper<SettlementRecord>()
                        .eq(SettlementRecord::getOrderItemId, orderItem.getId())
        );

        if (settlement == null) {
            throw new IllegalArgumentException("订单明细缺少结算记录，无法退款");
        }

        if (!SETTLEMENT_STATUS_SETTLED.equals(settlement.getStatus())) {
            throw new IllegalArgumentException("订单明细尚未结算完成，无法退款");
        }

        if (settlement.getTotalAmount() == null
                || settlement.getTotalAmount()
                .compareTo(orderItem.getAmount()) != 0) {
            throw new IllegalArgumentException("退款金额与结算快照不一致");
        }

        BigDecimal itemAmount = orderItem.getAmount();

        if (itemAmount == null || itemAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("退款金额异常，无法退款");
        }

        if (settlement.getTotalAmount() == null
                || settlement.getTotalAmount().compareTo(itemAmount) != 0) {
            throw new IllegalArgumentException("退款金额与结算快照不一致");
        }

        BigDecimal sellerAmount = settlement.getSellerAmount();
        BigDecimal feeAmount = settlement.getFeeAmount();

        if (sellerAmount == null || feeAmount == null
                || sellerAmount.add(feeAmount).compareTo(itemAmount) != 0) {
            throw new IllegalArgumentException("结算金额结构异常，无法退款");
        }

        BigDecimal refundAmount = itemAmount;
        BigDecimal discountAmount = BigDecimal.ZERO;
        int usedPoints = 0;

        if (migrated) {
            BigDecimal cashPayAmount = orderItem.getCashPayAmount();
            BigDecimal pointsDiscount = orderItem.getPointsDiscountAmount();
            Integer recordedPoints = orderItem.getPointsUsed();

            if (cashPayAmount == null
                    || pointsDiscount == null
                    || recordedPoints == null) {
                throw new BusinessException("订单明细缺少现金或积分快照，禁止退款");
            }

            if (cashPayAmount.compareTo(BigDecimal.ZERO) < 0
                    || pointsDiscount.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("订单明细现金或积分抵扣为负，禁止退款");
            }

            if (cashPayAmount.add(pointsDiscount).compareTo(itemAmount) != 0) {
                throw new BusinessException("明细现金与积分抵扣之和不等于原始金额，禁止退款");
            }

            if (pointsDiscount.movePointRight(2).intValue() != recordedPoints) {
                throw new BusinessException("积分抵扣金额与使用积分不一致，禁止退款");
            }

            // 单条明细现金支付可以为 0（整单现金支付仍至少 0.01 元），
            // 此时仅退积分、冲回商家货款，不产生买家现金入账
            refundAmount = cashPayAmount;
            discountAmount = pointsDiscount;
            usedPoints = recordedPoints;
        }

        if (merchant.getUserId() == null) {
            throw new IllegalArgumentException("商家未绑定用户，无法退款");
        }

        Long merchantUserId = merchant.getUserId();
        Long buyerUserId = order.getUserId();

        // 钱包统一按用户ID升序加锁，避免并发退款死锁
        TreeSet<Long> walletUserIds = new TreeSet<>(
                Arrays.asList(merchantUserId, buyerUserId)
        );

        Map<Long, Wallet> walletMap = new HashMap<>();

        for (Long userId : walletUserIds) {
            walletMap.put(userId, walletService.lockWallet(userId));
        }

        Wallet merchantWallet = walletMap.get(merchantUserId);
        Wallet buyerWallet = walletMap.get(buyerUserId);

        // 积分账户锁在钱包之后、平台账户之前，保持全局锁顺序
        if (migrated && (usedPoints > 0
                || GRANT_STATUS_GRANTED.equals(orderItem.getPointsGrantStatus()))) {
            pointsAccountService.lockAccount(buyerUserId);
        }

        PlatformAccount platformAccount =
                platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID);

        if (platformAccount == null) {
            throw new IllegalArgumentException("平台账户不存在，无法退款");
        }

        BigDecimal running = platformAccount.getBalance() == null
                ? BigDecimal.ZERO
                : platformAccount.getBalance();

        LocalDateTime now = LocalDateTime.now(clock);

        if (sellerAmount.compareTo(BigDecimal.ZERO) > 0) {

            int deducted = walletMapper.deductBalance(
                    merchantWallet.getId(),
                    merchantUserId,
                    sellerAmount
            );

            if (deducted != 1) {
                throw new IllegalArgumentException(
                        "商家钱包余额不足，无法完成退货冲正，退款已取消"
                );
            }

            int platformAdded = platformAccountMapper.addBalance(
                    PLATFORM_ACCOUNT_ID,
                    sellerAmount
            );

            if (platformAdded != 1) {
                throw new IllegalArgumentException("平台账户冲正失败，退款已取消");
            }

            PlatformFlow clawbackFlow = new PlatformFlow();
            clawbackFlow.setPlatformAccountId(PLATFORM_ACCOUNT_ID);
            clawbackFlow.setOrderId(order.getId());
            clawbackFlow.setAmount(sellerAmount);
            clawbackFlow.setRecordType(PLATFORM_FLOW_RETURN_CLAWBACK);
            clawbackFlow.setBalanceBefore(running);
            clawbackFlow.setBalanceAfter(running.add(sellerAmount));
            clawbackFlow.setDescription(
                    "退货冲正：收回商家已结算货款，子订单号："
                            + merchantOrder.getSubOrderNo()
            );

            platformFlowMapper.insert(clawbackFlow);

            running = running.add(sellerAmount);

            WalletRecord clawbackRecord = new WalletRecord();
            clawbackRecord.setUserId(merchantUserId);
            clawbackRecord.setOrderId(order.getId());
            clawbackRecord.setAmount(sellerAmount.negate());
            clawbackRecord.setRecordType(WALLET_RECORD_RETURN_CLAWBACK);
            clawbackRecord.setBusinessNo(
                    "RETURN-CLAWBACK-" + returnRequest.getId()
            );
            clawbackRecord.setDescription(
                    "退货冲正：扣回已结算货款，子订单号："
                            + merchantOrder.getSubOrderNo()
            );
            clawbackRecord.setCreatedAt(now);

            insertWalletRecord(clawbackRecord);
        }

        // 零现金明细：不写平台退款流水、不写买家现金流水，避免虚假入账
        if (refundAmount.compareTo(BigDecimal.ZERO) > 0) {

            int platformDeducted = platformAccountMapper.deductBalance(
                    PLATFORM_ACCOUNT_ID,
                    refundAmount
            );

            if (platformDeducted != 1) {
                throw new IllegalArgumentException("平台账户余额不足，退款失败");
            }

            PlatformFlow refundFlow = new PlatformFlow();
            refundFlow.setPlatformAccountId(PLATFORM_ACCOUNT_ID);
            refundFlow.setOrderId(order.getId());
            refundFlow.setAmount(refundAmount.negate());
            refundFlow.setRecordType(PLATFORM_FLOW_RETURN_REFUND);
            refundFlow.setBalanceBefore(running);
            refundFlow.setBalanceAfter(running.subtract(refundAmount));
            refundFlow.setDescription(
                    "退货退款：订单明细 " + orderItem.getId()
                            + "，子订单号：" + merchantOrder.getSubOrderNo()
            );

            platformFlowMapper.insert(refundFlow);

            int buyerAdded = walletMapper.addBalance(
                    buyerWallet.getId(),
                    buyerUserId,
                    refundAmount
            );

            if (buyerAdded != 1) {
                throw new IllegalArgumentException("买家钱包退款失败，请稍后重试");
            }

            WalletRecord refundRecord = new WalletRecord();
            refundRecord.setUserId(buyerUserId);
            refundRecord.setOrderId(order.getId());
            refundRecord.setAmount(refundAmount);
            refundRecord.setRecordType(WALLET_RECORD_RETURN_REFUND);
            refundRecord.setBusinessNo(
                    "RETURN-REFUND-" + returnRequest.getId()
            );
            refundRecord.setDescription(
                    "退货退款：订单明细 " + orderItem.getId()
                            + "，子订单号：" + merchantOrder.getSubOrderNo()
            );
            refundRecord.setCreatedAt(now);

            insertWalletRecord(refundRecord);
        }

        if (migrated) {
            reverseReturnPoints(returnRequest, orderItem, order, usedPoints);
            reverseReturnSubsidy(returnRequest, orderItem, discountAmount);
        }
    }

    /**
     * 退款通过后的积分处理：返还实际使用积分，必要时扣回已发积分。
     * 与现金退款处于同一事务，任一步失败整体回滚。
     */
    private void reverseReturnPoints(
            ReturnRequest returnRequest,
            OrderItem orderItem,
            Order order,
            int usedPoints) {

        if (usedPoints > 0) {
            pointsAccountService.addPoints(
                    order.getUserId(),
                    usedPoints,
                    POINTS_RECORD_RETURN_REFUND,
                    "RETURN-POINTS-REFUND-" + returnRequest.getId(),
                    "退款返还积分：订单明细 " + orderItem.getId(),
                    order.getId(),
                    orderItem.getId(),
                    "REFUND"
            );
        }

        String grantStatus = orderItem.getPointsGrantStatus();

        if (GRANT_STATUS_NONE.equals(grantStatus)) {
            if (orderItemMapper.markSkipped(orderItem.getId()) != 1) {
                throw new BusinessException("明细积分状态已变化，退款回滚");
            }
            return;
        }

        if (GRANT_STATUS_GRANTED.equals(grantStatus)) {
            int grantedPoints = orderItem.getPointsGranted() == null
                    ? 0
                    : orderItem.getPointsGranted();

            if (grantedPoints > 0) {
                // 允许扣成负余额：PointsAccountService 不做余额下限限制
                pointsAccountService.deductPoints(
                        order.getUserId(),
                        grantedPoints,
                        POINTS_RECORD_RETURN_CLAWBACK,
                        "RETURN-POINTS-CLAWBACK-" + returnRequest.getId(),
                        "退款扣回已发积分：订单明细 " + orderItem.getId(),
                        order.getId(),
                        orderItem.getId(),
                        "REFUND"
                );
            }

            if (orderItemMapper.markClawedBack(
                    orderItem.getId(), LocalDateTime.now(clock)) != 1) {
                throw new BusinessException("明细积分状态已变化，退款回滚");
            }
            return;
        }

        // 终态或历史排除：不重复处理
        if (GRANT_STATUS_SKIPPED.equals(grantStatus)
                || GRANT_STATUS_CLAWED_BACK.equals(grantStatus)
                || GRANT_STATUS_LEGACY_EXCLUDED.equals(grantStatus)) {
            return;
        }

        throw new BusinessException("明细积分发放状态异常，退款回滚");
    }

    /**
     * 已结算补贴台账冲回：只改状态与退款关联，不扣准备金、不写现金流水。
     */
    private void reverseReturnSubsidy(
            ReturnRequest returnRequest,
            OrderItem orderItem,
            BigDecimal discountAmount) {

        if (discountAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        PointsSubsidyRecord record =
                pointsSubsidyRecordMapper.selectByOrderItemIdForUpdate(
                        orderItem.getId());

        if (record == null) {
            throw new BusinessException("补贴台账缺失，退款回滚");
        }

        if (SUBSIDY_STATUS_REVERSED.equals(record.getStatus())) {
            if (Objects.equals(record.getReturnRequestId(), returnRequest.getId())) {
                // 同一退款申请的幂等重试
                return;
            }
            throw new BusinessException("补贴台账已由其他退款申请冲回");
        }

        if (!SUBSIDY_STATUS_SETTLED.equals(record.getStatus())
                || !SUBSIDY_RESERVE_RELEASED.equals(record.getReserveStatus())) {
            throw new BusinessException("补贴台账状态异常，无法冲回");
        }

        if (pointsSubsidyRecordMapper.markReversed(
                record.getId(), returnRequest.getId()) != 1) {
            throw new BusinessException("补贴台账冲回失败，退款回滚");
        }
    }

    /**
     * 子订单全部明细退货通过后标记 REFUNDED；全部子订单退款后主订单 REFUNDED。
     */
    private void syncOrderStatus(
            MerchantOrder merchantOrder,
            Order order) {

        List<OrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getMerchantOrderId, merchantOrder.getId())
        );

        boolean allApproved = !items.isEmpty();

        for (OrderItem item : items) {

            long approved = returnRequestMapper.selectCount(
                    new LambdaQueryWrapper<ReturnRequest>()
                            .eq(ReturnRequest::getOrderItemId, item.getId())
                            .eq(ReturnRequest::getStatus, STATUS_APPROVED)
            );

            if (approved == 0) {
                allApproved = false;
                break;
            }
        }

        if (!allApproved) {
            return;
        }

        merchantOrderMapper.markRefunded(merchantOrder.getId());

        int notRefunded = merchantOrderMapper.countNotRefundedByOrderId(
                order.getId()
        );

        if (notRefunded == 0) {
            orderMapper.markRefunded(order.getId());
        }
    }

    private void insertWalletRecord(WalletRecord record) {

        try {
            walletRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("该退货的退款流水已存在，请勿重复退款");
        }
    }

    private Merchant getApprovedMerchant(Long userId) {

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, userId)
        );

        if (merchant == null) {
            throw new IllegalArgumentException("当前账号不是商家，无法审核退货");
        }

        if (!MERCHANT_AUDIT_APPROVED.equals(merchant.getAuditStatus())) {
            throw new IllegalArgumentException("商家资质未通过审核，无法审核退货");
        }

        return merchant;
    }

    private Map<String, Object> pageResult(
            List<ReturnRequest> records,
            long total,
            int pageNo,
            int pageSize) {

        List<ReturnRequestResponse> list = new ArrayList<>();

        for (ReturnRequest record : records) {
            list.add(toResponse(record));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("list", list);
        result.put("total", total);
        result.put("page", pageNo);
        result.put("size", pageSize);
        result.put("totalPages", (total + pageSize - 1) / pageSize);

        return result;
    }

    private ReturnRequestResponse toResponse(ReturnRequest record) {

        OrderItem orderItem = orderItemMapper.selectById(
                record.getOrderItemId()
        );

        if (orderItem == null) {
            throw new IllegalArgumentException("退货对应的订单明细不存在");
        }

        MerchantOrder merchantOrder = merchantOrderMapper.selectById(
                orderItem.getMerchantOrderId()
        );

        if (merchantOrder == null) {
            throw new IllegalArgumentException("退货对应的商家子订单不存在");
        }

        Order order = orderMapper.selectById(merchantOrder.getOrderId());

        if (order == null) {
            throw new IllegalArgumentException("退货对应的主订单不存在");
        }

        return toResponse(record, orderItem, merchantOrder, order);
    }

    private ReturnRequestResponse toResponse(
            ReturnRequest record,
            OrderItem orderItem,
            MerchantOrder merchantOrder,
            Order order) {

        Merchant merchant = merchantMapper.selectById(
                merchantOrder.getMerchantId()
        );

        ReturnRequestResponse response = new ReturnRequestResponse();
        response.setId(record.getId());
        response.setOrderItemId(orderItem.getId());
        response.setOrderId(order.getId());
        response.setOrderNo(order.getOrderNo());
        response.setMerchantOrderId(merchantOrder.getId());
        response.setSubOrderNo(merchantOrder.getSubOrderNo());
        response.setMerchantId(merchantOrder.getMerchantId());
        response.setShopName(merchant == null ? null : merchant.getShopName());
        response.setProductName(orderItem.getProductName());
        response.setAmount(orderItem.getAmount());
        response.setReason(record.getReason());
        response.setStatus(record.getStatus());
        response.setMerchantRemark(record.getMerchantRemark());
        response.setCreatedAt(record.getCreatedAt());
        response.setAuditTime(record.getAuditTime());

        return response;
    }

    private void validatePage(int pageNo, int pageSize) {

        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须大于0");
        }

        if (pageSize < 1 || pageSize > 50) {
            throw new IllegalArgumentException("每页数量必须在1到50之间");
        }
    }

    private long offset(int pageNo, int pageSize) {
        return (long) (pageNo - 1) * pageSize;
    }
}
