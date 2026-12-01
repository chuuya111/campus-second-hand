package com.campus.backend;

import com.campus.backend.entity.OrderItem;
import com.campus.backend.service.PointsDiscountAllocator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 积分抵扣分摊纯计算测试（无数据库、无 Mock）。
 */
class PointsDiscountAllocatorTest {

    @Test
    void shouldReturnZeroDiscountWhenNoPointsUsed() {

        List<PointsDiscountAllocator.Allocation> result =
                PointsDiscountAllocator.allocate(items(item(100L, 10L, "150.00")), 0);

        assertEquals(1, result.size());
        assertDecimal("0.00", result.get(0).getDiscountAmount());
        assertDecimal("150.00", result.get(0).getCashPayAmount());
        assertEquals(0, result.get(0).getPointsUsed());
    }

    @Test
    void shouldConvertHundredPointsToOneYuan() {

        assertEquals(0, new BigDecimal("1.00")
                .compareTo(PointsDiscountAllocator.calculateDiscountAmount(100)));

        assertEquals(0, new BigDecimal("30.00")
                .compareTo(PointsDiscountAllocator.calculateDiscountAmount(3000)));
    }

    @Test
    void shouldRejectPointsNotMultipleOfHundred() {

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.calculateDiscountAmount(150));

        assertTrue(exception.getMessage().contains("100的整数倍"));
    }

    @Test
    void shouldRejectNegativePoints() {

        assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.calculateDiscountAmount(-100));
    }

    @Test
    void shouldRejectDiscountGreaterThanOrderAmount() {

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.allocate(
                        items(item(100L, 10L, "100.00")), 10100));

        assertTrue(exception.getMessage().contains("不能超过订单金额"));
    }

    @Test
    void shouldRejectWholeOrderCashBelowOneCent() {

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.allocate(
                        items(item(100L, 10L, "30.00")), 3000));

        assertTrue(exception.getMessage().contains("至少为0.01元"));
    }

    @Test
    void shouldAllowZeroCashOnSingleItemWhenWholeOrderKeepsCash() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "0.01"),
                        item(101L, 10L, "99.99")
                ),
                9900
        );

        assertDecimal("0.01", result.get(0).getDiscountAmount());
        assertDecimal("0.00", result.get(0).getCashPayAmount());
        assertEquals(1, result.get(0).getPointsUsed());

        assertDecimal("98.99", result.get(1).getDiscountAmount());
        assertDecimal("1.00", result.get(1).getCashPayAmount());
        assertEquals(9899, result.get(1).getPointsUsed());
    }

    @Test
    void shouldAllocateProportionallyAndGiveTailToLastItem() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "1.00"),
                        item(101L, 10L, "1.00"),
                        item(102L, 10L, "1.00")
                ),
                100
        );

        assertDecimal("0.33", result.get(0).getDiscountAmount());
        assertDecimal("0.33", result.get(1).getDiscountAmount());
        assertDecimal("0.34", result.get(2).getDiscountAmount());

        assertEquals(33, result.get(0).getPointsUsed());
        assertEquals(33, result.get(1).getPointsUsed());
        assertEquals(34, result.get(2).getPointsUsed());

        assertDecimal("0.67", result.get(0).getCashPayAmount());
        assertDecimal("0.67", result.get(1).getCashPayAmount());
        assertDecimal("0.66", result.get(2).getCashPayAmount());
    }

    @Test
    void shouldKeepTotalDiscountExactAcrossTwoItems() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "10.00"),
                        item(101L, 10L, "20.00")
                ),
                100
        );

        assertDecimal("0.33", result.get(0).getDiscountAmount());
        assertDecimal("0.67", result.get(1).getDiscountAmount());

        BigDecimal total = result.get(0).getDiscountAmount()
                .add(result.get(1).getDiscountAmount());

        assertDecimal("1.00", total);
    }

    @Test
    void shouldSupportMultiMerchantAndKeepMerchantOrderId() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "60.00"),
                        item(101L, 20L, "40.00")
                ),
                2000
        );

        assertEquals(10L, result.get(0).getMerchantOrderId().longValue());
        assertEquals(20L, result.get(1).getMerchantOrderId().longValue());

        assertDecimal("12.00", result.get(0).getDiscountAmount());
        assertDecimal("8.00", result.get(1).getDiscountAmount());

        assertEquals(1200, result.get(0).getPointsUsed());
        assertEquals(800, result.get(1).getPointsUsed());
    }

    @Test
    void shouldHandleExtremelyUnevenAmounts() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "0.01"),
                        item(101L, 10L, "999.99")
                ),
                100
        );

        assertDecimal("0.00", result.get(0).getDiscountAmount());
        assertDecimal("1.00", result.get(1).getDiscountAmount());
        assertDecimal("0.01", result.get(0).getCashPayAmount());
        assertDecimal("998.99", result.get(1).getCashPayAmount());
    }

    @Test
    void shouldHandleTinyLastItem() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "100.00"),
                        item(101L, 10L, "100.00"),
                        item(102L, 10L, "0.01")
                ),
                100
        );

        assertDecimal("0.50", result.get(0).getDiscountAmount());
        assertDecimal("0.50", result.get(1).getDiscountAmount());
        assertDecimal("0.00", result.get(2).getDiscountAmount());

        assertDecimal("0.01", result.get(2).getCashPayAmount());
    }

    @Test
    void shouldHandleMultipleRoundingItems() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "1.00"),
                        item(101L, 10L, "1.00"),
                        item(102L, 10L, "1.00"),
                        item(103L, 10L, "1.00"),
                        item(104L, 10L, "1.00"),
                        item(105L, 10L, "1.00")
                ),
                100
        );

        // 每条按比例取整为 0.16，剩余 4 分按余数相同优先靠后分配
        assertDecimal("0.16", result.get(0).getDiscountAmount());
        assertDecimal("0.16", result.get(1).getDiscountAmount());
        assertDecimal("0.17", result.get(2).getDiscountAmount());
        assertDecimal("0.17", result.get(3).getDiscountAmount());
        assertDecimal("0.17", result.get(4).getDiscountAmount());
        assertDecimal("0.17", result.get(5).getDiscountAmount());

        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalCash = BigDecimal.ZERO;

        for (PointsDiscountAllocator.Allocation allocation : result) {
            totalDiscount = totalDiscount.add(allocation.getDiscountAmount());
            totalCash = totalCash.add(allocation.getCashPayAmount());
        }

        assertDecimal("1.00", totalDiscount);
        assertDecimal("5.00", totalCash);
    }

    @Test
    void shouldAllocateOneYuanAcrossTwoHundredItems() {

        List<OrderItem> manyItems = new ArrayList<>();

        for (long i = 0; i < 200; i++) {
            manyItems.add(item(100L + i, 10L, "1.00"));
        }

        List<PointsDiscountAllocator.Allocation> result =
                PointsDiscountAllocator.allocate(manyItems, 100);

        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalCash = BigDecimal.ZERO;
        int nonZeroItems = 0;

        for (PointsDiscountAllocator.Allocation allocation : result) {

            assertTrue(allocation.getDiscountAmount().compareTo(
                    BigDecimal.ZERO) >= 0);

            assertDecimal("1.00", allocation.getCashPayAmount()
                    .add(allocation.getDiscountAmount()));

            if (allocation.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
                nonZeroItems++;
                assertDecimal("0.01", allocation.getDiscountAmount());
            }

            totalDiscount = totalDiscount.add(allocation.getDiscountAmount());
            totalCash = totalCash.add(allocation.getCashPayAmount());
        }

        assertDecimal("1.00", totalDiscount);
        assertDecimal("199.00", totalCash);
        assertEquals(100, nonZeroItems);
    }

    @Test
    void shouldAllocateTwoYuanAcrossTwoHundredItems() {

        List<OrderItem> manyItems = new ArrayList<>();

        for (long i = 0; i < 200; i++) {
            manyItems.add(item(100L + i, 10L, "1.00"));
        }

        List<PointsDiscountAllocator.Allocation> result =
                PointsDiscountAllocator.allocate(manyItems, 200);

        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalCash = BigDecimal.ZERO;

        for (PointsDiscountAllocator.Allocation allocation : result) {
            assertDecimal("0.01", allocation.getDiscountAmount());
            assertDecimal("0.99", allocation.getCashPayAmount());
            assertEquals(1, allocation.getPointsUsed());

            totalDiscount = totalDiscount.add(allocation.getDiscountAmount());
            totalCash = totalCash.add(allocation.getCashPayAmount());
        }

        assertDecimal("2.00", totalDiscount);
        assertDecimal("198.00", totalCash);
    }

    @Test
    void shouldHandleHundredItemsWithExtremelyUnevenAmounts() {

        List<OrderItem> manyItems = new ArrayList<>();

        manyItems.add(item(100L, 10L, "10000.00"));

        for (long i = 0; i < 99; i++) {
            manyItems.add(item(101L + i, 10L, "0.01"));
        }

        List<PointsDiscountAllocator.Allocation> result =
                PointsDiscountAllocator.allocate(manyItems, 10000);

        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalCash = BigDecimal.ZERO;

        for (PointsDiscountAllocator.Allocation allocation : result) {

            assertTrue(allocation.getDiscountAmount().compareTo(
                    BigDecimal.ZERO) >= 0);
            assertTrue(allocation.getCashPayAmount().compareTo(
                    BigDecimal.ZERO) >= 0);

            totalDiscount = totalDiscount.add(allocation.getDiscountAmount());
            totalCash = totalCash.add(allocation.getCashPayAmount());
        }

        assertDecimal("100.00", totalDiscount);
        assertDecimal("9900.99", totalCash);
    }

    @Test
    void shouldProduceLegalAllocationForRandomOrders() {

        Random random = new Random(20261126L);

        for (int round = 0; round < 200; round++) {

            int itemCount = 1 + random.nextInt(20);
            List<OrderItem> randomItems = new ArrayList<>();
            long totalCents = 0L;

            for (long i = 0; i < itemCount; i++) {
                long cents = 1 + random.nextInt(500000);
                totalCents += cents;
                randomItems.add(itemCents(100L + i, 10L, cents));
            }

            long maxDiscountCents = ((totalCents - 1) / 100) * 100;

            if (maxDiscountCents < 100) {
                continue;
            }

            long discountCents = 100L * (1 + random.nextInt(50));

            while (discountCents > maxDiscountCents) {
                discountCents -= 100;
            }

            if (discountCents < 100) {
                continue;
            }

            List<PointsDiscountAllocator.Allocation> result =
                    PointsDiscountAllocator.allocate(randomItems, (int) discountCents);

            BigDecimal expectedDiscount = BigDecimal.valueOf(discountCents, 2);
            BigDecimal expectedCash = BigDecimal.valueOf(
                    totalCents - discountCents, 2);

            BigDecimal sumDiscount = BigDecimal.ZERO;
            BigDecimal sumCash = BigDecimal.ZERO;
            int sumPoints = 0;

            for (int i = 0; i < result.size(); i++) {

                PointsDiscountAllocator.Allocation allocation = result.get(i);
                BigDecimal originalAmount = randomItems.get(i).getAmount();

                assertTrue(allocation.getDiscountAmount().compareTo(
                        BigDecimal.ZERO) >= 0);

                assertTrue(allocation.getDiscountAmount().compareTo(
                        originalAmount) <= 0);

                assertTrue(allocation.getCashPayAmount().compareTo(
                        BigDecimal.ZERO) >= 0);

                assertDecimal(originalAmount.toPlainString(),
                        allocation.getCashPayAmount().add(
                                allocation.getDiscountAmount()));

                assertDecimal(allocation.getDiscountAmount().toPlainString(),
                        BigDecimal.valueOf(allocation.getPointsUsed(), 2));

                sumDiscount = sumDiscount.add(allocation.getDiscountAmount());
                sumCash = sumCash.add(allocation.getCashPayAmount());
                sumPoints += allocation.getPointsUsed();
            }

            assertDecimal(expectedDiscount.toPlainString(), sumDiscount);
            assertDecimal(expectedCash.toPlainString(), sumCash);
            assertEquals(discountCents, sumPoints);
        }
    }

    @Test
    void shouldKeepAtLeastOneCentWhenDiscountNearTotal() {

        List<PointsDiscountAllocator.Allocation> result = PointsDiscountAllocator.allocate(
                items(
                        item(100L, 10L, "1.00"),
                        item(101L, 10L, "0.01")
                ),
                100
        );

        assertDecimal("0.99", result.get(0).getDiscountAmount());
        assertDecimal("0.01", result.get(1).getDiscountAmount());
        assertDecimal("0.01", result.get(0).getCashPayAmount());
        assertDecimal("0.00", result.get(1).getCashPayAmount());
    }

    @Test
    void shouldRejectEmptyItems() {

        assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.allocate(new ArrayList<>(), 0));
    }

    @Test
    void shouldRejectZeroTotalAmount() {

        assertThrows(IllegalArgumentException.class,
                () -> PointsDiscountAllocator.allocate(items(item(100L, 10L, "0.00")), 0));
    }

    private static List<OrderItem> items(OrderItem... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    private static OrderItem item(Long id, Long merchantOrderId, String amount) {

        OrderItem item = new OrderItem();
        item.setId(id);
        item.setMerchantOrderId(merchantOrderId);
        item.setAmount(new BigDecimal(amount));

        return item;
    }

    private static OrderItem itemCents(Long id, Long merchantOrderId, long cents) {

        OrderItem item = new OrderItem();
        item.setId(id);
        item.setMerchantOrderId(merchantOrderId);
        item.setAmount(BigDecimal.valueOf(cents, 2));

        return item;
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "expected " + expected + " but was " + actual);
    }
}
