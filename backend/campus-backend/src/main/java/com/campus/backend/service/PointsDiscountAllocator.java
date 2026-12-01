package com.campus.backend.service;

import com.campus.backend.entity.OrderItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 订单积分抵扣分摊计算器（纯函数，无数据库依赖）。
 *
 * <p>业务规则：</p>
 * <ul>
 *   <li>100 积分抵扣 1 元；</li>
 *   <li>只允许使用 100 的整数倍积分；</li>
 *   <li>抵扣金额不得超过订单应付金额；</li>
 *   <li>整笔订单使用积分后现金支付金额至少 0.01 元；</li>
 *   <li>按明细原始金额比例分摊抵扣，精确到 0.01 元，尾差分配给最后一个明细；</li>
 *   <li>单条明细允许现金金额为 0，但整单现金不得低于 0.01 元。</li>
 * </ul>
 *
 * <p>抵扣金额完全由后端根据积分数计算，前端不参与金额决定。</p>
 */
public final class PointsDiscountAllocator {

    /** 100 积分抵扣 1 元 */
    public static final int POINTS_PER_YUAN = 100;

    /** 整笔订单使用积分后至少保留的现金支付金额 */
    private static final BigDecimal MIN_CASH_PAY_AMOUNT = new BigDecimal("0.01");

    private static final int AMOUNT_SCALE = 2;

    private PointsDiscountAllocator() {
    }

    /**
     * 计算整单抵扣金额：100 积分 = 1 元。
     *
     * @param pointsUsed 使用积分，必须是非负的 100 的整数倍
     * @return 抵扣金额，精确到 0.01 元
     */
    public static BigDecimal calculateDiscountAmount(int pointsUsed) {

        if (pointsUsed < 0) {
            throw new IllegalArgumentException("使用积分不能为负数");
        }

        if (pointsUsed % POINTS_PER_YUAN != 0) {
            throw new IllegalArgumentException("使用积分必须为100的整数倍");
        }

        return BigDecimal.valueOf(pointsUsed)
                .divide(BigDecimal.valueOf(POINTS_PER_YUAN), AMOUNT_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * 按明细原始金额比例分摊抵扣金额。
     *
     * <p>分摊采用“分单位最大余数法”：先按比例向下取整到分，再把剩余的分
     * 依次分配给余数最大的明细；余数相同时优先分配给序号靠后的明细，保证结果
     * 确定性且与历史“尾差偏向后侧”行为一致。</p>
     *
     * <p>调用方必须先按明细 ID 升序传入，保证结果稳定可复现。</p>
     *
     * @param items      已加锁并按 ID 升序排列的订单明细
     * @param pointsUsed 使用积分，非负且为 100 的整数倍
     * @return 与入参顺序一致的明细分摊结果
     */
    public static List<Allocation> allocate(List<OrderItem> items, int pointsUsed) {

        BigDecimal discountAmount = calculateDiscountAmount(pointsUsed);

        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("订单明细不存在，支付失败");
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        int itemCount = items.size();
        long[] amountCents = new long[itemCount];
        long totalCents = 0L;

        for (int i = 0; i < itemCount; i++) {

            OrderItem item = items.get(i);

            if (item == null || item.getId() == null) {
                throw new IllegalArgumentException("订单明细数据异常，支付失败");
            }

            if (item.getAmount() == null
                    || item.getAmount().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("订单明细金额异常，支付失败");
            }

            amountCents[i] = item.getAmount().movePointRight(AMOUNT_SCALE).longValueExact();
            totalCents += amountCents[i];
            totalAmount = totalAmount.add(item.getAmount());
        }

        if (totalCents <= 0L) {
            throw new IllegalArgumentException("订单金额异常，无法支付");
        }

        if (discountAmount.compareTo(totalAmount) > 0) {
            throw new IllegalArgumentException("积分抵扣金额不能超过订单金额");
        }

        BigDecimal cashPayAmount = totalAmount.subtract(discountAmount);

        if (cashPayAmount.compareTo(MIN_CASH_PAY_AMOUNT) < 0) {
            throw new IllegalArgumentException("使用积分后现金支付金额至少为0.01元");
        }

        // 1 分 = 1 积分，整单抵扣的“分”数即使用积分数
        long discountCents = discountAmount.movePointRight(AMOUNT_SCALE).longValueExact();

        long[] discountCentsByItem = new long[itemCount];
        long[] remainderByItem = new long[itemCount];
        long flooredTotalCents = 0L;

        for (int i = 0; i < itemCount; i++) {

            long numerator = Math.multiplyExact(discountCents, amountCents[i]);

            discountCentsByItem[i] = numerator / totalCents;
            remainderByItem[i] = numerator % totalCents;
            flooredTotalCents += discountCentsByItem[i];
        }

        long extraCents = discountCents - flooredTotalCents;

        if (extraCents < 0L || extraCents >= itemCount) {
            throw new IllegalStateException("积分分摊余数异常，支付失败");
        }

        Integer[] priority = new Integer[itemCount];

        for (int i = 0; i < itemCount; i++) {
            priority[i] = i;
        }

        // 余数大者优先；余数相同则序号靠后者优先，保证确定性且不产生负抵扣
        Arrays.sort(priority, (left, right) -> {
            int compare = Long.compare(remainderByItem[right], remainderByItem[left]);
            return compare != 0 ? compare : Integer.compare(right, left);
        });

        for (int i = 0; i < extraCents; i++) {
            discountCentsByItem[priority[i]]++;
        }

        List<Allocation> allocations = new ArrayList<>(itemCount);
        long allocatedDiscountCents = 0L;
        long allocatedCashCents = 0L;
        int allocatedPoints = 0;

        for (int i = 0; i < itemCount; i++) {

            OrderItem item = items.get(i);
            long itemDiscountCents = discountCentsByItem[i];
            long itemAmountCents = amountCents[i];

            if (itemDiscountCents < 0L) {
                throw new IllegalStateException("积分分摊出现负抵扣，支付失败");
            }

            if (itemDiscountCents > itemAmountCents) {
                throw new IllegalArgumentException("积分分摊后明细抵扣超过明细金额，支付失败");
            }

            long itemCashCents = itemAmountCents - itemDiscountCents;
            int itemPoints = Math.toIntExact(itemDiscountCents);

            allocations.add(new Allocation(
                    item.getId(),
                    item.getMerchantOrderId(),
                    BigDecimal.valueOf(itemDiscountCents, AMOUNT_SCALE),
                    BigDecimal.valueOf(itemCashCents, AMOUNT_SCALE),
                    itemPoints
            ));

            allocatedDiscountCents += itemDiscountCents;
            allocatedCashCents += itemCashCents;
            allocatedPoints += itemPoints;
        }

        if (allocatedDiscountCents != discountCents) {
            // 理论上不可能发生，作为资金一致性最后一道防线
            throw new IllegalStateException("明细抵扣合计与整单抵扣金额不一致，支付失败");
        }

        if (allocatedCashCents != totalCents - discountCents) {
            throw new IllegalStateException("明细现金合计与整单现金支付金额不一致，支付失败");
        }

        if (allocatedPoints != pointsUsed) {
            throw new IllegalStateException("积分分摊结果与使用积分不一致，支付失败");
        }

        return allocations;
    }

    /**
     * 单条明细的分摊结果。
     */
    public static final class Allocation {

        private final Long orderItemId;

        private final Long merchantOrderId;

        private final BigDecimal discountAmount;

        private final BigDecimal cashPayAmount;

        private final int pointsUsed;

        public Allocation(
                Long orderItemId,
                Long merchantOrderId,
                BigDecimal discountAmount,
                BigDecimal cashPayAmount,
                int pointsUsed) {

            this.orderItemId = orderItemId;
            this.merchantOrderId = merchantOrderId;
            this.discountAmount = discountAmount;
            this.cashPayAmount = cashPayAmount;
            this.pointsUsed = pointsUsed;
        }

        public Long getOrderItemId() {
            return orderItemId;
        }

        public Long getMerchantOrderId() {
            return merchantOrderId;
        }

        public BigDecimal getDiscountAmount() {
            return discountAmount;
        }

        public BigDecimal getCashPayAmount() {
            return cashPayAmount;
        }

        public int getPointsUsed() {
            return pointsUsed;
        }
    }
}
