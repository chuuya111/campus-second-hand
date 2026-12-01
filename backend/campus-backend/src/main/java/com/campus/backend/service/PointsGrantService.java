package com.campus.backend.service;

import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 确认收货后的积分延迟发放服务。
 *
 * <p>规则（与第十一阶段已确认设计一致）：</p>
 * <ul>
 *   <li>以明细所属 {@code merchant_order.completed_at} 为起点，满 24 小时才可发放；</li>
 *   <li>存在 PENDING/APPROVED 退款申请的明细不发放；REJECTED 不阻塞；</li>
 *   <li>按明细已持久化的 {@code cash_pay_amount} 向下取整发放，抵扣部分不产生积分；</li>
 *   <li>明细状态 {@code NONE → GRANTED} 条件更新，确保只发放一次；</li>
 *   <li>积分账户、积分流水、明细状态在同一事务内提交或回滚。</li>
 * </ul>
 *
 * <p>锁顺序：{@code order_item} 行锁 → {@code return_request} 阻塞判断 →
 * {@code points_account}（由 {@link PointsAccountService} 内部加锁）。
 * 不修改订单、子订单收货状态，也不修改退款流程。</p>
 */
@Service
public class PointsGrantService {

    /** 延迟发放小时数 */
    private static final int GRANT_DELAY_HOURS = 24;

    private static final String GRANT_STATUS_NONE = "NONE";
    private static final String MERCHANT_ORDER_STATUS_COMPLETED = "COMPLETED";
    private static final String RECORD_TYPE_ORDER_GRANT = "ORDER_POINTS_GRANT";
    private static final String GRANT_SOURCE = "ORDER_GRANT";

    private final OrderItemMapper orderItemMapper;
    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderMapper orderMapper;
    private final ReturnRequestMapper returnRequestMapper;
    private final PointsAccountService pointsAccountService;
    private final OrderService orderService;
    private final Clock clock;

    @Autowired
    public PointsGrantService(
            OrderItemMapper orderItemMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderMapper orderMapper,
            ReturnRequestMapper returnRequestMapper,
            PointsAccountService pointsAccountService,
            OrderService orderService) {

        this(orderItemMapper, merchantOrderMapper, orderMapper, returnRequestMapper,
                pointsAccountService, orderService, Clock.systemDefaultZone());
    }

    /**
     * 可注入时钟的构造器，用于精确验证 24 小时边界。
     */
    public PointsGrantService(
            OrderItemMapper orderItemMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderMapper orderMapper,
            ReturnRequestMapper returnRequestMapper,
            PointsAccountService pointsAccountService,
            OrderService orderService,
            Clock clock) {

        this.orderItemMapper = orderItemMapper;
        this.merchantOrderMapper = merchantOrderMapper;
        this.orderMapper = orderMapper;
        this.returnRequestMapper = returnRequestMapper;
        this.pointsAccountService = pointsAccountService;
        this.orderService = orderService;
        this.clock = clock;
    }

    /**
     * 尝试为单条明细发放积分。
     *
     * @return true 表示本次完成发放（含应发 0 分的情况）；false 表示未满足条件而跳过
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean grantPointsForItem(Long orderItemId) {

        if (orderItemId == null) {
            throw new IllegalArgumentException("订单明细ID不能为空");
        }

        // 未迁移或部分迁移时不读写新增列，直接跳过
        if (orderService.getMigrationState() != OrderService.MigrationState.READY) {
            return false;
        }

        // 锁 1：明细行
        OrderItem orderItem = orderItemMapper.selectByIdWithPointsForUpdate(orderItemId);

        if (orderItem == null) {
            return false;
        }

        if (!GRANT_STATUS_NONE.equals(orderItem.getPointsGrantStatus())) {
            return false;
        }

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(orderItem.getMerchantOrderId());

        if (merchantOrder == null
                || !MERCHANT_ORDER_STATUS_COMPLETED.equals(merchantOrder.getStatus())
                || merchantOrder.getCompletedAt() == null) {
            return false;
        }

        LocalDateTime eligibleAt =
                merchantOrder.getCompletedAt().plusHours(GRANT_DELAY_HOURS);

        LocalDateTime now = LocalDateTime.now(clock);

        // 必须严格晚于 completed_at + 24h；恰好等于截止时刻仍归退款申请窗口
        if (!now.isAfter(eligibleAt)) {
            return false;
        }

        // 锁 2：退款申请互斥（PENDING/APPROVED 阻塞发放）
        List<Long> blockingReturnRequestIds =
                returnRequestMapper.selectBlockingIdsForUpdate(orderItemId);

        if (!blockingReturnRequestIds.isEmpty()) {
            return false;
        }

        BigDecimal cashPayAmount = orderItem.getCashPayAmount();

        if (cashPayAmount == null) {
            throw new BusinessException("订单明细缺少实付现金快照，禁止发放积分");
        }

        if (cashPayAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("订单明细实付现金为负，禁止发放积分");
        }

        // 1 元 = 1 积分，向下取整；抵扣部分不在现金快照内，不产生积分
        int grantedPoints = cashPayAmount
                .setScale(0, RoundingMode.FLOOR)
                .intValue();

        LocalDateTime grantedAt = now;

        int updated = orderItemMapper.markGranted(orderItemId, grantedPoints, grantedAt);

        if (updated != 1) {
            // 已被其他任务/线程发放
            return false;
        }

        if (grantedPoints == 0) {
            // 0 积分不写流水，但状态已置 GRANTED，避免反复扫描
            return true;
        }

        Order order = orderMapper.selectById(merchantOrder.getOrderId());

        if (order == null || order.getUserId() == null) {
            throw new BusinessException("订单或买家信息缺失，积分发放失败");
        }

        // 锁 3：积分账户（PointsAccountService 内部锁定并写流水）
        pointsAccountService.addPoints(
                order.getUserId(),
                grantedPoints,
                RECORD_TYPE_ORDER_GRANT,
                "POINTS-GRANT-" + orderItemId,
                "确认收货积分：" + merchantOrder.getSubOrderNo(),
                merchantOrder.getOrderId(),
                orderItemId,
                GRANT_SOURCE
        );

        return true;
    }

    /**
     * 计算某明细当前应发积分（仅用于展示/测试，不写库）。
     */
    public int calculateGrantedPoints(BigDecimal cashPayAmount) {

        if (cashPayAmount == null || cashPayAmount.compareTo(BigDecimal.ZERO) < 0) {
            return 0;
        }

        return cashPayAmount.setScale(0, RoundingMode.FLOOR).intValue();
    }

    /**
     * 到期时间，供调度器计算扫描截止点。
     */
    public static LocalDateTime cutoffBefore(LocalDateTime now) {
        return now.minusHours(GRANT_DELAY_HOURS);
    }
}
