package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 店铺主页公开信息。
 *
 * <p>只包含买家可见字段：不包含费率、真实姓名、手机号、银行账号、
 * 证件图片、userId 等内部或隐私字段。无有效评价时统计值为 null，
 * 由前端展示“暂无评分”，不返回虚构的 0。</p>
 */
@Data
public class ShopInfoResponse {

    private Long merchantId;

    private String shopName;

    private String shopDescription;

    /** 商家等级（A8 只读展示） */
    private Integer level;

    /** 买家评价商家的评价总数（含已通过退货的评价） */
    private long reviewCount;

    /** 有效评价数（排除对应订单明细存在 APPROVED 退货的评价） */
    private long validReviewCount;

    /** 好评率 = 好评数 / 有效评价数 × 100%；无有效评价时为 null */
    private BigDecimal positiveRate;

    /** 满意度 = 有效评价平均星级 / 5 × 100%；无有效评价时为 null */
    private BigDecimal satisfactionRate;

    /** 有效评价平均星级；无有效评价时为 null */
    private BigDecimal averageRating;

    /** 在售商品数量 */
    private long onSaleProductCount;
}
