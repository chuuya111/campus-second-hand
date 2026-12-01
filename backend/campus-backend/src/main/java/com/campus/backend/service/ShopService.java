package com.campus.backend.service;

import com.campus.backend.dto.ProductPageResponse;
import com.campus.backend.dto.ReviewStatRow;
import com.campus.backend.dto.ReviewView;
import com.campus.backend.dto.ShopInfoResponse;
import com.campus.backend.dto.ShopReviewPageResponse;
import com.campus.backend.dto.ShopReviewView;
import com.campus.backend.entity.Merchant;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ReviewMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 买家端店铺主页。
 *
 * <p>只读聚合：商家公开资料、A9 评价统计、买家评价商家的公开评价、
 * 商家在售商品。评价与商品统计全部复用现有 Mapper 口径，
 * 不写任何评价、商品、商家、订单数据，也不对外暴露费率与隐私字段。</p>
 */
@Service
public class ShopService {

    private static final String AUDIT_APPROVED = "APPROVED";

    private static final String NOT_FOUND_MESSAGE = "店铺不存在或暂未开放";

    private static final String ANONYMOUS_REVIEWER = "匿名用户";

    private static final int DEFAULT_SIZE = 10;

    private static final int MAX_SIZE = 50;

    private final MerchantMapper merchantMapper;
    private final ReviewMapper reviewMapper;
    private final ProductService productService;

    public ShopService(
            MerchantMapper merchantMapper,
            ReviewMapper reviewMapper,
            ProductService productService) {

        this.merchantMapper = merchantMapper;
        this.reviewMapper = reviewMapper;
        this.productService = productService;
    }

    /**
     * 店铺公开信息（含 A9 信用统计与在售商品数）。
     */
    public ShopInfoResponse getShopInfo(Long merchantId) {

        Merchant merchant = requirePublicMerchant(merchantId);

        ReviewStatRow stats = reviewMapper.selectMerchantStats(merchantId);

        long total = longValue(stats == null ? null : stats.getTotalCount());
        long valid = longValue(stats == null ? null : stats.getValidCount());
        long positive = longValue(
                stats == null ? null : stats.getPositiveCount());

        ShopInfoResponse response = new ShopInfoResponse();
        response.setMerchantId(merchant.getId());
        response.setShopName(merchant.getShopName());

        String description = merchant.getShopDescription();
        response.setShopDescription(
                description == null || description.trim().isEmpty()
                        ? null
                        : description);

        // A8 等级只读展示，不对外暴露费率
        response.setLevel(merchant.getLevel());

        response.setReviewCount(total);
        response.setValidReviewCount(valid);
        response.setPositiveRate(positiveRate(valid, positive));
        response.setAverageRating(averageRating(stats, valid));
        response.setSatisfactionRate(
                satisfactionRate(response.getAverageRating()));
        response.setOnSaleProductCount(
                productService.countOnSaleProducts(merchantId));

        return response;
    }

    /**
     * 店铺公开评价分页：只包含买家评价商家的记录。
     */
    public ShopReviewPageResponse getShopReviews(
            Long merchantId,
            Integer page,
            Integer size) {

        requirePublicMerchant(merchantId);

        int pageNo = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1
                ? DEFAULT_SIZE
                : Math.min(size, MAX_SIZE);

        long offset = (long) (pageNo - 1) * pageSize;

        List<ReviewView> rows = reviewMapper.selectMerchantReviews(
                merchantId, offset, pageSize);
        long total = reviewMapper.countMerchantReviews(merchantId);

        List<ShopReviewView> list = new ArrayList<>();

        for (ReviewView row : rows) {
            list.add(toShopReview(row));
        }

        ReviewStatRow stats = reviewMapper.selectMerchantStats(merchantId);

        long valid = longValue(stats == null ? null : stats.getValidCount());
        long positive = longValue(
                stats == null ? null : stats.getPositiveCount());

        ShopReviewPageResponse response = new ShopReviewPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(pageNo);
        response.setSize(pageSize);
        response.setTotalPages(total == 0
                ? 0
                : (int) ((total + pageSize - 1) / pageSize));
        response.setReviewCount(
                longValue(stats == null ? null : stats.getTotalCount()));
        response.setValidReviewCount(valid);
        response.setPositiveRate(positiveRate(valid, positive));
        response.setAverageRating(averageRating(stats, valid));
        response.setSatisfactionRate(
                satisfactionRate(response.getAverageRating()));

        return response;
    }

    /**
     * 店铺商品分页：按状态筛选（在售 / 已售出 / 已下架）。
     */
    public ProductPageResponse getShopProducts(
            Long merchantId,
            String status,
            Integer page,
            Integer size) {

        requirePublicMerchant(merchantId);

        return productService.getShopProductsByStatus(
                merchantId, status, page, size);
    }

    /**
     * 校验商家可公开展示：不存在、未审核通过等一律同一 404，
     * 不向买家泄露商家审核状态差异。
     */
    private Merchant requirePublicMerchant(Long merchantId) {

        if (merchantId == null || merchantId <= 0) {
            throw new NotFoundException(NOT_FOUND_MESSAGE);
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null
                || !AUDIT_APPROVED.equals(merchant.getAuditStatus())) {
            throw new NotFoundException(NOT_FOUND_MESSAGE);
        }

        return merchant;
    }

    private ShopReviewView toShopReview(ReviewView row) {

        ShopReviewView view = new ShopReviewView();
        view.setId(row.getId());
        view.setReviewerName(maskReviewerName(row.getReviewerName()));
        view.setRating(row.getRating());
        view.setContent(row.getContent());
        view.setCreatedAt(row.getCreatedAt());
        view.setProductId(row.getProductId());
        view.setProductName(row.getProductName());

        boolean valid = Boolean.TRUE.equals(row.getValid());
        view.setValid(valid);
        view.setRefunded(!valid);

        return view;
    }

    /**
     * 评价人脱敏：不公开任何真实账号信息。
     */
    private String maskReviewerName(String username) {

        if (username == null) {
            return ANONYMOUS_REVIEWER;
        }

        String trimmed = username.trim();

        if (trimmed.length() <= 1) {
            return ANONYMOUS_REVIEWER;
        }

        return trimmed.substring(0, 1) + "***";
    }

    private long longValue(Long value) {
        return value == null ? 0L : value;
    }

    /**
     * 好评率；无有效评价时返回 null，不虚构 0 分。
     */
    private BigDecimal positiveRate(long valid, long positive) {

        if (valid == 0) {
            return null;
        }

        return BigDecimal.valueOf(positive)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(valid), 2, RoundingMode.HALF_UP);
    }

    /**
     * 有效评价平均星级；无有效评价时返回 null。
     */
    private BigDecimal averageRating(ReviewStatRow stats, long valid) {

        if (valid == 0 || stats == null || stats.getAverageRating() == null) {
            return null;
        }

        return stats.getAverageRating().setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 满意度 = 平均星级 / 5 × 100%；无有效评价时返回 null。
     */
    private BigDecimal satisfactionRate(BigDecimal averageRating) {

        if (averageRating == null) {
            return null;
        }

        return averageRating
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(5), 2, RoundingMode.HALF_UP);
    }
}
