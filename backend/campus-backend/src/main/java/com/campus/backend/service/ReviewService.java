package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.MerchantReviewTask;
import com.campus.backend.dto.MerchantReviewTaskPageResponse;
import com.campus.backend.dto.ReviewCreateRequest;
import com.campus.backend.dto.ReviewPageResponse;
import com.campus.backend.dto.ReviewStatRow;
import com.campus.backend.dto.ReviewSummary;
import com.campus.backend.dto.ReviewView;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.Review;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.ReviewMapper;
import com.campus.backend.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 买卖双方评价。
 *
 * <p>评价锚点为真实订单明细：买家只能评价自己已完成收货的商品，
 * 商家只能评价自己实际交易过的买家；退货待审核/已退款不可评价。
 * 统计实时计算，不写 merchant 表的等级或满意度字段。</p>
 */
@Service
public class ReviewService {

    public static final String TYPE_BUYER_TO_SELLER = "BUYER_TO_SELLER";
    public static final String TYPE_MERCHANT_TO_BUYER = "MERCHANT_TO_BUYER";

    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_REFUNDED = "REFUNDED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String RETURN_PENDING = "PENDING";
    private static final String RETURN_APPROVED = "APPROVED";
    private static final String MERCHANT_AUDIT_APPROVED = "APPROVED";

    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 50;

    private final UserService userService;
    private final AdminService adminService;
    private final ReviewMapper reviewMapper;
    private final OrderItemMapper orderItemMapper;
    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderMapper orderMapper;
    private final MerchantMapper merchantMapper;
    private final ProductMapper productMapper;
    private final ReturnRequestMapper returnRequestMapper;
    private final UserMapper userMapper;

    public ReviewService(
            UserService userService,
            AdminService adminService,
            ReviewMapper reviewMapper,
            OrderItemMapper orderItemMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderMapper orderMapper,
            MerchantMapper merchantMapper,
            ProductMapper productMapper,
            ReturnRequestMapper returnRequestMapper,
            UserMapper userMapper) {

        this.userService = userService;
        this.adminService = adminService;
        this.reviewMapper = reviewMapper;
        this.orderItemMapper = orderItemMapper;
        this.merchantOrderMapper = merchantOrderMapper;
        this.orderMapper = orderMapper;
        this.merchantMapper = merchantMapper;
        this.productMapper = productMapper;
        this.returnRequestMapper = returnRequestMapper;
        this.userMapper = userMapper;
    }

    // ==================== 创建评价 ====================

    /**
     * 买家评价商家（同时作为商品评价）。
     */
    @Transactional
    public ReviewView createBuyerReview(
            String authorization,
            ReviewCreateRequest request) {

        User user = userService.getCurrentUser(authorization);

        validateRequest(request);

        OrderItem item = orderItemMapper.selectById(request.getOrderItemId());

        if (item == null) {
            throw new NotFoundException("订单商品不存在");
        }

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(item.getMerchantOrderId());

        if (merchantOrder == null) {
            throw new NotFoundException("商家子订单不存在");
        }

        Order order = orderMapper.selectById(merchantOrder.getOrderId());

        if (order == null) {
            throw new NotFoundException("订单不存在");
        }

        // 只能评价自己的订单，防止修改请求参数评价其他买家的订单
        if (!user.getId().equals(order.getUserId())) {
            throw new ForbiddenException("无权评价其他买家的订单");
        }

        validateTransactionReviewable(order, merchantOrder, item.getId());

        Merchant merchant = merchantMapper.selectById(merchantOrder.getMerchantId());

        if (merchant == null) {
            throw new NotFoundException("商家不存在");
        }

        ensureNotReviewed(item.getId(), TYPE_BUYER_TO_SELLER);

        Review review = buildReview(
                item.getId(),
                user.getId(),
                merchant.getUserId(),
                TYPE_BUYER_TO_SELLER,
                request
        );

        insertReview(review);

        User reviewee = userMapper.selectById(merchant.getUserId());

        return buildView(
                review,
                item,
                merchantOrder,
                merchant,
                user,
                reviewee
        );
    }

    /**
     * 商家评价买家，评价结果用于买家好评率。
     */
    @Transactional
    public ReviewView createMerchantReview(
            String authorization,
            ReviewCreateRequest request) {

        User user = userService.getCurrentUser(authorization);

        validateRequest(request);

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, user.getId())
        );

        if (merchant == null) {
            throw new ForbiddenException("当前用户不是商家");
        }

        if (!MERCHANT_AUDIT_APPROVED.equals(merchant.getAuditStatus())) {
            throw new ForbiddenException("商家审核未通过，不能评价买家");
        }

        OrderItem item = orderItemMapper.selectById(request.getOrderItemId());

        if (item == null) {
            throw new NotFoundException("订单商品不存在");
        }

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(item.getMerchantOrderId());

        if (merchantOrder == null) {
            throw new NotFoundException("商家子订单不存在");
        }

        // 只能评价自己实际交易过的订单，防止修改请求参数评价其他商家订单
        if (!merchant.getId().equals(merchantOrder.getMerchantId())) {
            throw new ForbiddenException("无权评价其他商家的订单");
        }

        Order order = orderMapper.selectById(merchantOrder.getOrderId());

        if (order == null) {
            throw new NotFoundException("订单不存在");
        }

        validateTransactionReviewable(order, merchantOrder, item.getId());

        ensureNotReviewed(item.getId(), TYPE_MERCHANT_TO_BUYER);

        Review review = buildReview(
                item.getId(),
                user.getId(),
                order.getUserId(),
                TYPE_MERCHANT_TO_BUYER,
                request
        );

        insertReview(review);

        User buyer = userMapper.selectById(order.getUserId());

        return buildView(
                review,
                item,
                merchantOrder,
                merchant,
                user,
                buyer
        );
    }

    // ==================== 分页展示 ====================

    /**
     * 商品评价分页，同时返回商品商家信息与商家满意度。
     */
    public ReviewPageResponse getProductReviews(
            Long productId,
            Integer page,
            Integer size) {

        Product product = productMapper.selectById(productId);

        if (product == null) {
            throw new NotFoundException("商品不存在");
        }

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<ReviewView> list = reviewMapper.selectProductReviews(
                productId, offset, normalizedSize);
        long total = reviewMapper.countProductReviews(productId);

        ReviewSummary summary = toSummary(
                reviewMapper.selectProductStats(productId));

        ReviewPageResponse response = buildPage(
                list, total, normalizedPage, normalizedSize, summary);

        Merchant merchant = merchantMapper.selectById(product.getMerchantId());

        if (merchant != null) {
            response.setMerchantId(merchant.getId());
            response.setShopName(merchant.getShopName());
            response.setSatisfactionRate(toSummary(
                    reviewMapper.selectMerchantStats(merchant.getId()))
                    .getSatisfactionRate());
        }

        return response;
    }

    /**
     * 商家评价分页 + 满意度。
     */
    public ReviewPageResponse getMerchantReviews(
            Long merchantId,
            Integer page,
            Integer size) {

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new NotFoundException("商家不存在");
        }

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<ReviewView> list = reviewMapper.selectMerchantReviews(
                merchantId, offset, normalizedSize);
        long total = reviewMapper.countMerchantReviews(merchantId);

        ReviewSummary summary = toSummary(
                reviewMapper.selectMerchantStats(merchantId));

        ReviewPageResponse response = buildPage(
                list, total, normalizedPage, normalizedSize, summary);

        response.setMerchantId(merchant.getId());
        response.setShopName(merchant.getShopName());
        response.setSatisfactionRate(summary.getSatisfactionRate());

        return response;
    }

    /**
     * 商家满意度摘要（供商家相关页面展示）。
     */
    public ReviewSummary getMerchantSummary(Long merchantId) {

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new NotFoundException("商家不存在");
        }

        return toSummary(reviewMapper.selectMerchantStats(merchantId));
    }

    /**
     * 当前用户收到的评价分页。
     *
     * @param reviewType 可选，限定评价方向；买家好评率传 MERCHANT_TO_BUYER
     */
    public ReviewPageResponse getReceivedReviews(
            String authorization,
            String reviewType,
            Integer page,
            Integer size) {

        User user = userService.getCurrentUser(authorization);

        String normalizedType = normalizeReviewType(reviewType);

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<ReviewView> list = reviewMapper.selectReceivedReviews(
                user.getId(), normalizedType, offset, normalizedSize);
        long total = reviewMapper.countReceivedReviews(
                user.getId(), normalizedType);

        ReviewSummary summary = toSummary(
                reviewMapper.selectReceivedStats(user.getId(), normalizedType));

        return buildPage(list, total, normalizedPage, normalizedSize, summary);
    }

    /**
     * 某订单下的评价，供订单页判断“是否已评价”。
     */
    public ReviewPageResponse getOrderReviews(
            String authorization,
            Long orderId,
            Integer page,
            Integer size) {

        User user = userService.getCurrentUser(authorization);

        Order order = orderMapper.selectById(orderId);

        if (order == null) {
            throw new NotFoundException("订单不存在");
        }

        if (!isOrderParticipant(order, user)) {
            throw new ForbiddenException("无权查看该订单评价");
        }

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<ReviewView> list = reviewMapper.selectOrderReviews(
                orderId, offset, normalizedSize);
        long total = reviewMapper.countOrderReviews(orderId);

        return buildPage(list, total, normalizedPage, normalizedSize, null);
    }

    /**
     * 商家待评价买家任务分页。
     */
    public MerchantReviewTaskPageResponse getMerchantReviewTasks(
            String authorization,
            Integer page,
            Integer size) {

        User user = userService.getCurrentUser(authorization);

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, user.getId())
        );

        if (merchant == null) {
            throw new ForbiddenException("当前用户不是商家");
        }

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<MerchantReviewTask> list = reviewMapper.selectMerchantReviewTasks(
                merchant.getId(), offset, normalizedSize);
        long total = reviewMapper.countMerchantReviewTasks(merchant.getId());

        for (MerchantReviewTask task : list) {
            boolean reviewed = Boolean.TRUE.equals(task.getReviewed());
            task.setReviewable(!reviewed);
            task.setBlockedReason(reviewed ? "该交易已评价买家" : null);
        }

        MerchantReviewTaskPageResponse response =
                new MerchantReviewTaskPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        response.setTotalPages(totalPages(total, normalizedSize));

        return response;
    }

    /**
     * 管理员评价查询。
     */
    public ReviewPageResponse getAdminReviews(
            String authorization,
            String reviewType,
            Long merchantId,
            Long userId,
            Boolean valid,
            Integer page,
            Integer size) {

        adminService.requireAdmin(authorization);

        String normalizedType = normalizeReviewType(reviewType);

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<ReviewView> list = reviewMapper.selectAdminReviews(
                normalizedType, merchantId, userId, valid, offset, normalizedSize);
        long total = reviewMapper.countAdminReviews(
                normalizedType, merchantId, userId, valid);

        return buildPage(list, total, normalizedPage, normalizedSize, null);
    }

    // ==================== 内部校验与构造 ====================

    private void validateRequest(ReviewCreateRequest request) {

        if (request == null || request.getOrderItemId() == null) {
            throw new IllegalArgumentException("请选择要评价的订单商品");
        }

        Integer rating = request.getRating();

        if (rating == null || rating < 1 || rating > 5) {
            throw new IllegalArgumentException("评分必须在1到5之间");
        }

        if (request.getContent() != null) {
            String content = request.getContent().trim();

            if (content.length() > 1000) {
                throw new IllegalArgumentException("评价内容不能超过1000个字");
            }

            request.setContent(content.isEmpty() ? null : content);
        }
    }

    /**
     * 交易状态校验：只有已完成收货且当前没有待审核/已通过退货的明细可评价。
     */
    private void validateTransactionReviewable(
            Order order,
            MerchantOrder merchantOrder,
            Long orderItemId) {

        if (STATUS_REFUNDED.equals(merchantOrder.getStatus())
                || STATUS_REFUNDED.equals(order.getStatus())) {
            throw new BusinessException("该订单商品已退款，不能评价");
        }

        if (STATUS_CANCELLED.equals(order.getStatus())) {
            throw new BusinessException("订单已取消，不能评价");
        }

        if (!STATUS_COMPLETED.equals(merchantOrder.getStatus())
                || merchantOrder.getCompletedAt() == null) {
            throw new BusinessException("订单尚未完成收货，暂不能评价");
        }

        List<ReturnRequest> returnRequests = returnRequestMapper.selectList(
                new LambdaQueryWrapper<ReturnRequest>()
                        .eq(ReturnRequest::getOrderItemId, orderItemId)
        );

        for (ReturnRequest returnRequest : returnRequests) {

            if (RETURN_APPROVED.equals(returnRequest.getStatus())) {
                throw new BusinessException("该订单商品已退款，不能评价");
            }

            if (RETURN_PENDING.equals(returnRequest.getStatus())) {
                throw new BusinessException("该订单商品退货审核中，暂不能评价");
            }
        }
    }

    private void ensureNotReviewed(Long orderItemId, String reviewType) {

        Long count = reviewMapper.selectCount(
                new LambdaQueryWrapper<Review>()
                        .eq(Review::getOrderItemId, orderItemId)
                        .eq(Review::getReviewType, reviewType)
        );

        if (count != null && count > 0) {
            throw new BusinessException("该订单商品已评价，请勿重复评价");
        }
    }

    private Review buildReview(
            Long orderItemId,
            Long reviewerId,
            Long revieweeId,
            String reviewType,
            ReviewCreateRequest request) {

        Review review = new Review();
        review.setOrderItemId(orderItemId);
        review.setReviewerId(reviewerId);
        review.setRevieweeId(revieweeId);
        review.setReviewType(reviewType);
        review.setRating(request.getRating());
        review.setContent(request.getContent());
        review.setCreatedAt(LocalDateTime.now());

        return review;
    }

    private void insertReview(Review review) {

        try {
            reviewMapper.insert(review);

        } catch (DuplicateKeyException e) {
            // 唯一索引兜底：并发下重复提交也只允许一条
            throw new BusinessException("该订单商品已评价，请勿重复评价");
        }
    }

    private ReviewView buildView(
            Review review,
            OrderItem item,
            MerchantOrder merchantOrder,
            Merchant merchant,
            User reviewer,
            User reviewee) {

        ReviewView view = new ReviewView();
        view.setId(review.getId());
        view.setOrderItemId(item.getId());
        view.setProductId(item.getProductId());
        view.setProductName(item.getProductName());
        view.setMerchantOrderId(merchantOrder.getId());
        view.setMerchantId(merchant.getId());
        view.setShopName(merchant.getShopName());
        view.setReviewerId(reviewer.getId());
        view.setReviewerName(reviewer.getUsername());
        view.setRevieweeId(review.getRevieweeId());
        view.setRevieweeName(reviewee == null ? null : reviewee.getUsername());
        view.setReviewType(review.getReviewType());
        view.setRating(review.getRating());
        view.setContent(review.getContent());
        view.setCreatedAt(review.getCreatedAt());
        view.setValid(Boolean.TRUE);

        return view;
    }

    private boolean isOrderParticipant(Order order, User user) {

        if ("ADMIN".equals(user.getRole())) {
            return true;
        }

        if (order.getUserId().equals(user.getId())) {
            return true;
        }

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, user.getId())
        );

        if (merchant == null) {
            return false;
        }

        Long count = merchantOrderMapper.selectCount(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, order.getId())
                        .eq(MerchantOrder::getMerchantId, merchant.getId())
        );

        return count != null && count > 0;
    }

    private ReviewSummary toSummary(ReviewStatRow row) {

        ReviewSummary summary = new ReviewSummary();

        long total = row == null || row.getTotalCount() == null
                ? 0L : row.getTotalCount();
        long valid = row == null || row.getValidCount() == null
                ? 0L : row.getValidCount();
        long positive = row == null || row.getPositiveCount() == null
                ? 0L : row.getPositiveCount();

        summary.setReviewCount(total);
        summary.setValidReviewCount(valid);
        summary.setPositiveCount(positive);

        BigDecimal average = row == null || row.getAverageRating() == null
                ? BigDecimal.ZERO
                : row.getAverageRating();

        summary.setAverageRating(average.setScale(2, RoundingMode.HALF_UP));

        BigDecimal positiveRate = valid == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(positive)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(valid), 2, RoundingMode.HALF_UP);

        summary.setPositiveRate(positiveRate.setScale(2, RoundingMode.HALF_UP));

        // 商家满意度 = 有效评价平均星级 ÷ 5 × 100%；无有效评价时为 null
        if (valid == 0) {
            summary.setSatisfactionRate(null);
        } else {
            BigDecimal satisfaction = average
                    .multiply(BigDecimal.valueOf(100))
                    .divide(new BigDecimal("5"), 2, RoundingMode.HALF_UP);
            summary.setSatisfactionRate(satisfaction);
        }

        return summary;
    }

    private ReviewPageResponse buildPage(
            List<ReviewView> list,
            long total,
            int page,
            int size,
            ReviewSummary summary) {

        ReviewPageResponse response = new ReviewPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(page);
        response.setSize(size);
        response.setTotalPages(totalPages(total, size));
        response.setSummary(summary);

        return response;
    }

    private int totalPages(long total, int size) {

        return total == 0 ? 0 : (int) ((total + size - 1) / size);
    }

    private int normalizePage(Integer page) {

        return page == null || page < 1 ? 1 : page;
    }

    private int normalizeSize(Integer size) {

        if (size == null || size < 1) {
            return DEFAULT_SIZE;
        }

        return Math.min(size, MAX_SIZE);
    }

    private String normalizeReviewType(String reviewType) {

        if (reviewType == null || reviewType.isBlank()) {
            return null;
        }

        String normalized = reviewType.trim().toUpperCase();

        if (!TYPE_BUYER_TO_SELLER.equals(normalized)
                && !TYPE_MERCHANT_TO_BUYER.equals(normalized)) {
            throw new IllegalArgumentException("评价类型不正确");
        }

        return normalized;
    }
}
