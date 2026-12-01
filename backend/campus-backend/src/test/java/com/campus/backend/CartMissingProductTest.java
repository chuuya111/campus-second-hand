package com.campus.backend;

import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.service.CartService;
import com.campus.backend.utils.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 购物车中关联商品记录完全不存在时的安全性测试（S4-5-6-3）
 * 使用 Mock 构造真实数据库中因外键约束无法产生的孤儿购物车数据
 */
class CartMissingProductTest {

    @Test
    void shouldHandleMissingProductWithoutError() {

        CartItemMapper cartItemMapper = mock(CartItemMapper.class);
        ProductMapper productMapper = mock(ProductMapper.class);
        ProductImageMapper productImageMapper =
                mock(ProductImageMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        JwtUtil jwtUtil = mock(JwtUtil.class);

        when(jwtUtil.getUserId("test-token")).thenReturn(1L);

        User user = new User();
        user.setId(1L);
        user.setStatus("ACTIVE");
        when(userMapper.selectById(1L)).thenReturn(user);

        CartItem item = new CartItem();
        item.setId(100L);
        item.setUserId(1L);
        item.setProductId(999999L);
        item.setQuantity(2);
        item.setSelected(1);

        when(cartItemMapper.selectList(any())).thenReturn(List.of(item));
        when(productMapper.selectBatchIds(any())).thenReturn(List.of());
        when(productImageMapper.selectList(any())).thenReturn(List.of());

        CartService cartService = new CartService(
                cartItemMapper,
                productMapper,
                productImageMapper,
                userMapper,
                jwtUtil
        );

        Map<String, Object> data = cartService.getCart("test-token");

        assertNotNull(data);
        assertEquals(1, data.get("itemCount"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) data.get("items");

        assertEquals(1, items.size());
        assertEquals(false, items.get(0).get("available"));
        assertEquals("商品不存在", items.get(0).get("unavailableReason"));

        @SuppressWarnings("unchecked")
        Map<String, Object> productInfo =
                (Map<String, Object>) items.get(0).get("product");

        assertNotNull(productInfo);
        assertFalse(productInfo.containsKey("id"));
        assertEquals(1, data.get("unavailableCount"));
    }
}
