package com.campus.backend;

import com.campus.backend.dto.AdminOrderDetailResponse;
import com.campus.backend.dto.AdminOrderListItemResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.service.AdminOrderQueryService;
import com.campus.backend.service.AdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理员订单查询口径测试：手续费必须来自结算快照，主/子订单正确分组。
 */
class AdminOrderQueryServiceTest {

    private AdminService adminService;
    private OrderMapper orderMapper;
    private MerchantOrderMapper merchantOrderMapper;
    private OrderItemMapper orderItemMapper;
    private SettlementRecordMapper settlementRecordMapper;
    private ReturnRequestMapper returnRequestMapper;
    private MerchantMapper merchantMapper;
    private UserMapper userMapper;

    private AdminOrderQueryService service;

    @BeforeEach
    void setUp() {

        adminService = mock(AdminService.class);
        orderMapper = mock(OrderMapper.class);
        merchantOrderMapper = mock(MerchantOrderMapper.class);
        orderItemMapper = mock(OrderItemMapper.class);
        settlementRecordMapper = mock(SettlementRecordMapper.class);
        returnRequestMapper = mock(ReturnRequestMapper.class);
        merchantMapper = mock(MerchantMapper.class);
        userMapper = mock(UserMapper.class);

        service = new AdminOrderQueryService(
                adminService,
                orderMapper,
                merchantOrderMapper,
                orderItemMapper,
                settlementRecordMapper,
                returnRequestMapper,
                merchantMapper,
                userMapper
        );
    }

    @Test
    void shouldUseSettlementSnapshotAndGroupByMerchant() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        Order order = new Order();
        order.setId(10L);
        order.setOrderNo("ORDER-10");
        order.setUserId(100L);
        order.setTotalAmount(new BigDecimal("100.00"));
        order.setStatus("COMPLETED");
        order.setCreatedAt(LocalDateTime.of(2026, 11, 20, 10, 0));
        order.setPaidAt(LocalDateTime.of(2026, 11, 20, 10, 1));
        order.setCompletedAt(LocalDateTime.of(2026, 11, 21, 10, 1));

        when(orderMapper.selectById(10L)).thenReturn(order);

        User buyer = new User();
        buyer.setId(100L);
        buyer.setUsername("buyer01");
        when(userMapper.selectById(100L)).thenReturn(buyer);

        MerchantOrder first = new MerchantOrder();
        first.setId(20L);
        first.setOrderId(10L);
        first.setMerchantId(200L);
        first.setSubOrderNo("SUB-20");
        first.setStatus("COMPLETED");
        first.setTotalAmount(new BigDecimal("60.00"));
        first.setCompletedAt(LocalDateTime.of(2026, 11, 21, 10, 1));

        MerchantOrder second = new MerchantOrder();
        second.setId(21L);
        second.setOrderId(10L);
        second.setMerchantId(201L);
        second.setSubOrderNo("SUB-21");
        second.setStatus("COMPLETED");
        second.setTotalAmount(new BigDecimal("40.00"));

        when(merchantOrderMapper.selectList(any()))
                .thenReturn(List.of(first, second));

        OrderItem itemOne = new OrderItem();
        itemOne.setId(1L);
        itemOne.setMerchantOrderId(20L);
        itemOne.setProductName("教材A");
        itemOne.setPrice(new BigDecimal("60.00"));
        itemOne.setQuantity(1);
        itemOne.setAmount(new BigDecimal("60.00"));

        OrderItem itemTwo = new OrderItem();
        itemTwo.setId(2L);
        itemTwo.setMerchantOrderId(21L);
        itemTwo.setProductName("耳机B");
        itemTwo.setPrice(new BigDecimal("40.00"));
        itemTwo.setQuantity(1);
        itemTwo.setAmount(new BigDecimal("40.00"));

        when(orderItemMapper.selectByMerchantOrderIds(any()))
                .thenReturn(List.of(itemOne, itemTwo));

        // 结算快照费率 0.5% / 1%，与商家当前费率 5% 不同，验证未用当前费率倒推
        SettlementRecord settlementOne = new SettlementRecord();
        settlementOne.setId(1L);
        settlementOne.setOrderItemId(1L);
        settlementOne.setMerchantId(200L);
        settlementOne.setTotalAmount(new BigDecimal("60.00"));
        settlementOne.setFeeRate(new BigDecimal("0.0050"));
        settlementOne.setFeeAmount(new BigDecimal("0.30"));
        settlementOne.setSellerAmount(new BigDecimal("59.70"));
        settlementOne.setStatus("SETTLED");

        SettlementRecord settlementTwo = new SettlementRecord();
        settlementTwo.setId(2L);
        settlementTwo.setOrderItemId(2L);
        settlementTwo.setMerchantId(201L);
        settlementTwo.setTotalAmount(new BigDecimal("40.00"));
        settlementTwo.setFeeRate(new BigDecimal("0.0100"));
        settlementTwo.setFeeAmount(new BigDecimal("0.40"));
        settlementTwo.setSellerAmount(new BigDecimal("39.60"));
        settlementTwo.setStatus("SETTLED");

        when(settlementRecordMapper.selectList(any()))
                .thenReturn(List.of(settlementOne, settlementTwo));

        ReturnRequest approved = new ReturnRequest();
        approved.setOrderItemId(2L);
        approved.setStatus("APPROVED");
        when(returnRequestMapper.selectByOrderItemIds(any()))
                .thenReturn(List.of(approved));

        Merchant merchantOne = new Merchant();
        merchantOne.setId(200L);
        merchantOne.setShopName("小店A");
        merchantOne.setLevel(2);
        merchantOne.setFeeRate(new BigDecimal("0.0500"));

        Merchant merchantTwo = new Merchant();
        merchantTwo.setId(201L);
        merchantTwo.setShopName("小店B");
        merchantTwo.setLevel(4);
        merchantTwo.setFeeRate(new BigDecimal("0.0500"));

        when(merchantMapper.selectBatchIds(any()))
                .thenReturn(List.of(merchantOne, merchantTwo));

        AdminOrderDetailResponse detail =
                service.getOrderDetail("Bearer admin-token", 10L);

        assertEquals("ORDER-10", detail.getOrderNo());
        assertEquals("buyer01", detail.getBuyerName());
        assertEquals(2, detail.getSubOrders().size());

        AdminOrderDetailResponse.AdminSubOrderResponse firstSub =
                detail.getSubOrders().get(0);
        assertEquals("SUB-20", firstSub.getSubOrderNo());
        assertEquals("小店A", firstSub.getShopName());
        assertEquals(2, firstSub.getMerchantLevel());
        assertEquals("SETTLED", firstSub.getSettlementStatus());
        assertEquals(new BigDecimal("0.30"), firstSub.getTotalFeeAmount());
        assertEquals(new BigDecimal("59.70"), firstSub.getTotalSellerAmount());

        AdminOrderDetailResponse.AdminOrderItemResponse firstItem =
                firstSub.getItems().get(0);
        assertEquals(new BigDecimal("0.0050"), firstItem.getFeeRate());
        assertEquals(new BigDecimal("0.30"), firstItem.getFeeAmount());
        assertEquals("NONE", firstItem.getRefundStatus());

        AdminOrderDetailResponse.AdminOrderItemResponse secondItem =
                detail.getSubOrders().get(1).getItems().get(0);
        assertEquals(new BigDecimal("0.0100"), secondItem.getFeeRate());
        assertEquals(new BigDecimal("0.40"), secondItem.getFeeAmount());
        assertEquals("APPROVED", secondItem.getRefundStatus());
    }

    @Test
    void shouldReturnNullFeeWhenNoSettlementRecord() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        Order order = new Order();
        order.setId(11L);
        order.setOrderNo("ORDER-11");
        order.setUserId(101L);
        order.setTotalAmount(new BigDecimal("20.00"));
        order.setStatus("PAID");

        when(orderMapper.selectById(11L)).thenReturn(order);

        MerchantOrder sub = new MerchantOrder();
        sub.setId(30L);
        sub.setOrderId(11L);
        sub.setMerchantId(300L);
        sub.setSubOrderNo("SUB-30");
        sub.setStatus("PAID");
        sub.setTotalAmount(new BigDecimal("20.00"));

        when(merchantOrderMapper.selectList(any())).thenReturn(List.of(sub));

        OrderItem item = new OrderItem();
        item.setId(5L);
        item.setMerchantOrderId(30L);
        item.setProductName("台灯");
        item.setPrice(new BigDecimal("20.00"));
        item.setQuantity(1);
        item.setAmount(new BigDecimal("20.00"));

        when(orderItemMapper.selectByMerchantOrderIds(any()))
                .thenReturn(List.of(item));
        when(settlementRecordMapper.selectList(any())).thenReturn(List.of());
        when(returnRequestMapper.selectByOrderItemIds(any()))
                .thenReturn(List.of());
        when(merchantMapper.selectBatchIds(any())).thenReturn(List.of());

        AdminOrderDetailResponse detail =
                service.getOrderDetail("Bearer admin-token", 11L);

        AdminOrderDetailResponse.AdminSubOrderResponse subOrder =
                detail.getSubOrders().get(0);

        assertNull(subOrder.getTotalFeeAmount());
        assertNull(subOrder.getTotalSellerAmount());
        assertEquals("UNSETTLED", subOrder.getSettlementStatus());
        assertNull(subOrder.getItems().get(0).getFeeRate());
        assertEquals("NONE", subOrder.getItems().get(0).getRefundStatus());
    }

    @Test
    void shouldPageAllPlatformOrders() {

        when(adminService.requireAdmin("Bearer admin-token"))
                .thenReturn(new User());

        AdminOrderListItemResponse row = new AdminOrderListItemResponse();
        row.setOrderId(10L);
        row.setOrderNo("ORDER-10");

        when(orderMapper.countAdminOrders("ORDER", "PAID")).thenReturn(1L);
        when(orderMapper.selectAdminOrders("ORDER", "PAID", 0L, 10))
                .thenReturn(List.of(row));

        Map<String, Object> data =
                service.listOrders("Bearer admin-token", "  ORDER  ", "PAID", 1, 10);

        assertEquals(1L, data.get("total"));
        assertEquals(1L, data.get("totalPages"));
        assertEquals(List.of(row), data.get("list"));

        verify(orderMapper).countAdminOrders("ORDER", "PAID");
    }

    @Test
    void shouldRejectNonAdmin() {

        when(adminService.requireAdmin(any()))
                .thenThrow(new ForbiddenException("没有管理员权限"));

        assertThrows(
                ForbiddenException.class,
                () -> service.listOrders("Bearer user-token", null, null, 1, 10)
        );
    }

    @Test
    void shouldFailWhenOrderMissing() {

        when(adminService.requireAdmin(any())).thenReturn(new User());
        when(orderMapper.selectById(anyLong())).thenReturn(null);

        assertThrows(
                NotFoundException.class,
                () -> service.getOrderDetail("Bearer admin-token", 999L)
        );
    }
}
