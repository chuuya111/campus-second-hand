
package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.CartAddRequest;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CartService {

    // 单条购物车明细允许的最大数量
    private static final int MAX_QUANTITY = 999;

    private final CartItemMapper cartItemMapper;
    private final ProductMapper productMapper;
    private final ProductImageMapper productImageMapper;
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    public CartService(
            CartItemMapper cartItemMapper,
            ProductMapper productMapper,
            ProductImageMapper productImageMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil) {

        this.cartItemMapper = cartItemMapper;
        this.productMapper = productMapper;
        this.productImageMapper = productImageMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 添加商品到购物车
     * 同一用户重复添加同一商品时合并数量
     */
    @Transactional(rollbackFor = Exception.class)
    public CartItem addItem(String token, CartAddRequest request) {

        Long userId = getCurrentUserId(token);

        if (request == null || request.getProductId() == null) {
            throw new IllegalArgumentException("商品ID不能为空");
        }

        int quantity = request.getQuantity() == null
                ? 1
                : request.getQuantity();

        validateQuantity(quantity);

        Product product = productMapper.selectById(request.getProductId());

        if (product == null) {
            throw new IllegalArgumentException("商品不存在");
        }

        if (product.getDeleted() != null && product.getDeleted() == 1) {
            throw new IllegalArgumentException("商品已删除，无法加入购物车");
        }

        if (!"ON_SALE".equals(product.getStatus())) {
            throw new IllegalArgumentException("商品未上架，不能加入购物车");
        }

        if (product.getStock() == null || product.getStock() <= 0) {
            throw new IllegalArgumentException("商品库存不足，无法加入购物车");
        }

        CartItem existing = cartItemMapper.selectOne(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .eq(CartItem::getProductId, product.getId())
        );

        if (existing != null) {
            return mergeQuantity(existing, quantity, product);
        }

        CartItem item = new CartItem();
        item.setUserId(userId);
        item.setProductId(product.getId());
        item.setQuantity(quantity);
        item.setSelected(1);
        item.setCreatedAt(LocalDateTime.now());

        try {
            cartItemMapper.insert(item);
        } catch (DuplicateKeyException e) {
            // 并发重复添加时，唯一约束会阻止重复插入，这里改为合并数量
            CartItem concurrent = cartItemMapper.selectOne(
                    new LambdaQueryWrapper<CartItem>()
                            .eq(CartItem::getUserId, userId)
                            .eq(CartItem::getProductId, product.getId())
            );

            if (concurrent == null) {
                throw new IllegalArgumentException("加入购物车失败，请重试");
            }

            return mergeQuantity(concurrent, quantity, product);
        }

        return item;
    }

    /**
     * 查询当前用户的购物车
     * 商品价格、库存、状态均以数据库当前数据为准
     */
    public Map<String, Object> getCart(String token) {

        Long userId = getCurrentUserId(token);

        List<CartItem> cartItems = cartItemMapper.selectList(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .orderByDesc(CartItem::getCreatedAt)
                        .orderByDesc(CartItem::getId)
        );

        List<Long> productIds = new ArrayList<>();

        for (CartItem cartItem : cartItems) {
            productIds.add(cartItem.getProductId());
        }

        Map<Long, Product> productMap = new HashMap<>();
        Map<Long, String> imageMap = new HashMap<>();

        if (!productIds.isEmpty()) {
            for (Product product : productMapper.selectBatchIds(productIds)) {
                productMap.put(product.getId(), product);
            }

            List<ProductImage> images = productImageMapper.selectList(
                    new LambdaQueryWrapper<ProductImage>()
                            .in(ProductImage::getProductId, productIds)
                            .orderByAsc(ProductImage::getSortOrder)
            );

            for (ProductImage image : images) {
                imageMap.putIfAbsent(image.getProductId(), image.getImageUrl());
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();

        int totalQuantity = 0;
        int selectedQuantity = 0;
        int unavailableCount = 0;

        BigDecimal selectedAmount = BigDecimal.ZERO;

        for (CartItem cartItem : cartItems) {

            Product product = productMap.get(cartItem.getProductId());

            String unavailableReason = getUnavailableReason(
                    product,
                    cartItem.getQuantity()
            );

            boolean available = unavailableReason == null;

            BigDecimal price = product == null || product.getPrice() == null
                    ? BigDecimal.ZERO
                    : product.getPrice();

            BigDecimal subtotal = price.multiply(
                    BigDecimal.valueOf(cartItem.getQuantity())
            );

            Map<String, Object> productInfo = new LinkedHashMap<>();

            if (product != null) {
                productInfo.put("id", product.getId());
                productInfo.put("name", product.getName());
                productInfo.put("price", product.getPrice());
                productInfo.put("stock", product.getStock());
                productInfo.put("status", product.getStatus());
                productInfo.put("conditionLevel", product.getConditionLevel());
                productInfo.put("imageUrl", imageMap.get(product.getId()));
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", cartItem.getId());
            item.put("productId", cartItem.getProductId());
            item.put("quantity", cartItem.getQuantity());
            item.put("selected", cartItem.getSelected());
            item.put("createdAt", cartItem.getCreatedAt());
            item.put("subtotal", subtotal);
            item.put("available", available);
            item.put("unavailableReason", unavailableReason);
            item.put("product", productInfo);

            items.add(item);

            totalQuantity += cartItem.getQuantity();

            if (cartItem.getSelected() != null
                    && cartItem.getSelected() == 1) {

                selectedQuantity += cartItem.getQuantity();

                // 只有「已勾选且当前可购买」的商品才计入待结算金额
                if (available) {
                    selectedAmount = selectedAmount.add(subtotal);
                }
            }

            if (!available) {
                unavailableCount++;
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("itemCount", items.size());
        data.put("totalQuantity", totalQuantity);
        data.put("selectedQuantity", selectedQuantity);
        data.put("selectedAmount", selectedAmount);
        data.put("unavailableCount", unavailableCount);

        return data;
    }

    /**
     * 修改购物车商品数量
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateQuantity(
            String token,
            Long cartItemId,
            Integer quantity) {

        Long userId = getCurrentUserId(token);

        validateQuantity(quantity);

        CartItem cartItem = getOwnedItem(cartItemId, userId);

        Product product = productMapper.selectById(cartItem.getProductId());

        if (product == null) {
            throw new IllegalArgumentException("商品不存在");
        }

        if (product.getDeleted() != null && product.getDeleted() == 1) {
            throw new IllegalArgumentException("商品已删除，无法修改数量");
        }

        if (!"ON_SALE".equals(product.getStatus())) {
            throw new IllegalArgumentException("商品已下架，无法修改数量");
        }

        if (product.getStock() == null
                || quantity > product.getStock()) {
            throw new IllegalArgumentException(
                    "商品库存不足，当前库存 "
                            + (product.getStock() == null ? 0 : product.getStock())
                            + " 件"
            );
        }

        cartItem.setQuantity(quantity);
        cartItemMapper.updateById(cartItem);
    }

    /**
     * 修改购物车商品勾选状态
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateSelected(
            String token,
            Long cartItemId,
            Integer selected) {

        Long userId = getCurrentUserId(token);

        if (selected == null || (selected != 0 && selected != 1)) {
            throw new IllegalArgumentException("勾选状态只能是0或1");
        }

        CartItem cartItem = getOwnedItem(cartItemId, userId);

        cartItem.setSelected(selected);
        cartItemMapper.updateById(cartItem);
    }

    /**
     * 批量修改勾选状态（全选 / 取消全选 / 批量勾选）。
     *
     * <p>itemIds 为空时作用于当前用户全部购物车记录；指定 itemIds 时先校验
     * 所有记录都属于当前用户且全部存在，校验通过后再一次性更新，
     * 避免出现部分成功、部分失败却被当作全部成功的情况。</p>
     *
     * @return 实际更新条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int updateSelectedBatch(
            String token,
            List<Long> itemIds,
            Integer selected) {

        Long userId = getCurrentUserId(token);

        if (selected == null || (selected != 0 && selected != 1)) {
            throw new IllegalArgumentException("勾选状态只能是0或1");
        }

        // 不传 itemIds 表示全选 / 取消全选当前用户全部购物车记录
        if (itemIds == null || itemIds.isEmpty()) {

            return cartItemMapper.update(
                    null,
                    new LambdaUpdateWrapper<CartItem>()
                            .eq(CartItem::getUserId, userId)
                            .set(CartItem::getSelected, selected)
            );
        }

        Set<Long> idSet = new LinkedHashSet<>();

        for (Long itemId : itemIds) {

            if (itemId == null) {
                throw new IllegalArgumentException("购物车商品ID不能为空");
            }

            idSet.add(itemId);
        }

        List<CartItem> ownedItems = cartItemMapper.selectList(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .in(CartItem::getId, idSet)
        );

        if (ownedItems.size() != idSet.size()) {
            throw new IllegalArgumentException("购物车商品不存在或不属于当前用户");
        }

        return cartItemMapper.update(
                null,
                new LambdaUpdateWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .in(CartItem::getId, idSet)
                        .set(CartItem::getSelected, selected)
        );
    }

    /**
     * 删除单条购物车商品
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteItem(String token, Long cartItemId) {

        Long userId = getCurrentUserId(token);

        CartItem cartItem = getOwnedItem(cartItemId, userId);

        cartItemMapper.deleteById(cartItem.getId());
    }

    /**
     * 批量删除购物车商品
     * 只会删除当前用户自己的记录，返回实际删除条数
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteItems(String token, List<Long> itemIds) {

        Long userId = getCurrentUserId(token);

        if (itemIds == null || itemIds.isEmpty()) {
            throw new IllegalArgumentException("请选择要删除的购物车商品");
        }

        for (Long itemId : itemIds) {
            if (itemId == null) {
                throw new IllegalArgumentException("购物车商品ID不能为空");
            }
        }

        return cartItemMapper.delete(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .in(CartItem::getId, itemIds)
        );
    }

    /**
     * 从已校验的 JWT 中获取当前登录用户
     * 不信任任何客户端传入的 userId
     */
    private Long getCurrentUserId(String token) {

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("请先登录");
        }

        Long userId;

        try {
            userId = jwtUtil.getUserId(token);
        } catch (Exception e) {
            throw new IllegalArgumentException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new IllegalArgumentException("账号状态异常，无法使用购物车");
        }

        return user.getId();
    }

    /**
     * 查询购物车记录并校验归属
     */
    private CartItem getOwnedItem(Long cartItemId, Long userId) {

        if (cartItemId == null) {
            throw new IllegalArgumentException("购物车商品ID不能为空");
        }

        CartItem cartItem = cartItemMapper.selectById(cartItemId);

        if (cartItem == null) {
            throw new IllegalArgumentException("购物车商品不存在");
        }

        if (!userId.equals(cartItem.getUserId())) {
            throw new IllegalArgumentException("无权操作他人的购物车商品");
        }

        return cartItem;
    }

    /**
     * 合并已存在的购物车数量，并校验库存
     */
    private CartItem mergeQuantity(
            CartItem existing,
            int quantity,
            Product product) {

        int newQuantity = existing.getQuantity() + quantity;

        if (newQuantity > MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "单个商品最多只能添加 " + MAX_QUANTITY + " 件"
            );
        }

        if (product.getStock() == null || newQuantity > product.getStock()) {
            throw new IllegalArgumentException(
                    "商品库存不足，当前库存 "
                            + (product.getStock() == null ? 0 : product.getStock())
                            + " 件"
            );
        }

        existing.setQuantity(newQuantity);
        cartItemMapper.updateById(existing);

        return existing;
    }

    /**
     * 校验购买数量
     */
    private void validateQuantity(Integer quantity) {

        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("商品数量必须大于0");
        }

        if (quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "单个商品最多只能购买 " + MAX_QUANTITY + " 件"
            );
        }
    }

    /**
     * 计算商品当前是否可购买，可购买返回 null
     */
    private String getUnavailableReason(
            Product product,
            Integer quantity) {

        if (product == null) {
            return "商品不存在";
        }

        if (product.getDeleted() != null && product.getDeleted() == 1) {
            return "商品已删除";
        }

        if (!"ON_SALE".equals(product.getStatus())) {
            return "商品已下架";
        }

        if (product.getStock() == null || product.getStock() <= 0) {
            return "商品已售罄";
        }

        if (quantity != null && quantity > product.getStock()) {
            return "库存不足，仅剩 " + product.getStock() + " 件";
        }

        return null;
    }
}
