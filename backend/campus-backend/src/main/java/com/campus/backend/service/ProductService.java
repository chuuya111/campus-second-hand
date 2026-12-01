
package com.campus.backend.service;
import java.time.LocalDateTime;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.ProductCreateRequest;
import com.campus.backend.dto.ProductPageResponse;
import com.campus.backend.entity.Category;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductAudit;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.mapper.CategoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.ProductAuditMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.ReviewMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;


@Service
public class ProductService {

    /** product.description 为 TEXT，utf8mb4 下最大 65535 字节 */
    private static final int MAX_DESCRIPTION_BYTES = 65535;

    /** product.condition_level 为 varchar(30) */
    private static final int MAX_CONDITION_LENGTH = 30;

    /** product.name 为 varchar(150) */
    private static final int MAX_NAME_LENGTH = 150;

    /** product_image.image_url 为 varchar(500) */
    private static final int MAX_IMAGE_URL_LENGTH = 500;

    /** product.price / product.original_price 为 decimal(10,2) */
    private static final int MAX_PRICE_SCALE = 2;
    private static final BigDecimal MAX_PRICE =
            new BigDecimal("99999999.99");

    /** product.size 为 varchar(100) */
    private static final int MAX_SIZE_LENGTH = 100;

    /** 买家列表排序参数白名单，非白名单值按默认排序处理 */
    private static final Set<String> SUPPORTED_SORTS = Set.of(
            "price_asc",
            "price_desc",
            "sales_desc",
            "rating_desc");

    /** 店铺主页商品状态筛选白名单：在售、已售出（库存为0）、已下架 */
    private static final Set<String> SHOP_PRODUCT_STATUSES = Set.of(
            "ON_SALE",
            "SOLD",
            "OFF_SALE");

    /**
     * 好评率排序：BUYER_TO_SELLER 有效评价中 rating >= 4 的占比。
     *
     * <p>有效评价口径直接复用 A9 的 {@link ReviewMapper#VALID_CONDITION}：
     * 排除对应订单明细存在 APPROVED 退货申请的评价。
     * 采用标量子查询聚合，不与评价表 JOIN，因此不会让商品在分页结果中
     * 重复出现，也不会产生逐商品的 N+1 查询。</p>
     */
    private static final String RATING_DESC_ORDER_SQL =
            "ORDER BY (SELECT COALESCE("
                    + "SUM(CASE WHEN r.rating >= 4 THEN 1 ELSE 0 END)"
                    + " * 100.0 / NULLIF(COUNT(*), 0), 0) "
                    + "FROM review r "
                    + "JOIN order_item oi ON oi.id = r.order_item_id "
                    + "WHERE oi.product_id = product.id "
                    + "AND r.review_type = 'BUYER_TO_SELLER' "
                    + "AND " + ReviewMapper.VALID_CONDITION
                    + ") DESC, product.sales DESC, product.id DESC";

    /** product_audit.audit_remark 为 varchar(500) */
    private static final int MAX_AUDIT_REMARK_LENGTH = 500;

    private final ProductMapper productMapper;
    private final ProductImageMapper productImageMapper;
    private final ProductAuditMapper productAuditMapper;
    private final MerchantMapper merchantMapper;
    private final CategoryMapper categoryMapper;
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    public ProductService(
            ProductMapper productMapper,
            ProductImageMapper productImageMapper,
            ProductAuditMapper productAuditMapper,
            MerchantMapper merchantMapper,
            CategoryMapper categoryMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil) {
        this.productMapper = productMapper;
        this.productImageMapper = productImageMapper;
        this.productAuditMapper = productAuditMapper;
        this.merchantMapper = merchantMapper;
        this.categoryMapper = categoryMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 发布商品
     */
    @Transactional(rollbackFor = Exception.class)
    public Product createProduct(String token, ProductCreateRequest request) {

        // 1. 检查请求参数
        validateRequest(request);

        // 2. 从 JWT 中获取当前用户 ID
        Long userId = jwtUtil.getUserId(token);

        if (userId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        // 3. 查询用户
        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new UnauthorizedException("登录用户不存在");
        }

        if (!"USER".equals(user.getRole())
                || !"ACTIVE".equals(user.getStatus())) {
            throw new ForbiddenException("当前用户无权发布商品");
        }

        // 4. 查询当前用户对应的商家
        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, userId)
        );

        if (merchant == null) {
            throw new BusinessException("当前用户尚未申请商家");
        }

        if (!"APPROVED".equals(merchant.getAuditStatus())) {
            throw new BusinessException("商家尚未审核通过，不能发布商品");
        }

        // 5. 检查商品分类
        if (request.getCategoryId() != null) {
            Category category = categoryMapper.selectById(
                    request.getCategoryId()
            );

            if (category == null || category.getStatus() == null
                    || category.getStatus() != 1) {
                throw new BusinessException("商品分类不存在或已停用");
            }
        }

        // 6. 创建商品
        Product product = new Product();
        product.setMerchantId(merchant.getId());
        product.setCategoryId(request.getCategoryId());
        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());
        product.setOriginalPrice(request.getOriginalPrice());
        product.setStock(request.getStock());
        product.setSales(0);
        product.setConditionLevel(request.getConditionLevel());
        product.setSize(request.getSize());
        product.setNegotiable(request.getNegotiable());

        // 新商品默认待审核
        product.setStatus("PENDING");

        productMapper.insert(product);

        // 7. 保存商品图片
        List<String> imageUrls = request.getImageUrls();

        if (imageUrls != null && !imageUrls.isEmpty()) {
            for (int i = 0; i < imageUrls.size(); i++) {
                ProductImage image = new ProductImage();
                image.setProductId(product.getId());
                image.setImageUrl(imageUrls.get(i).trim());
                image.setSortOrder(i);

                productImageMapper.insert(image);
            }
        }

        // 8. 创建商品审核记录
        ProductAudit audit = new ProductAudit();
        audit.setProductId(product.getId());
        audit.setAuditStatus("PENDING");
        audit.setAuditRemark("商品已提交，等待管理员审核");
        audit.setCreatedAt(LocalDateTime.now());

        productAuditMapper.insert(audit);

        return product;
    }

    /**
     * 查询当前商家发布的商品
     */
    public List<Product> getMyProducts(String token) {

        Long userId = jwtUtil.getUserId(token);

        if (userId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null
                || !"USER".equals(user.getRole())
                || !"ACTIVE".equals(user.getStatus())) {
            throw new ForbiddenException("当前用户无权查询商家商品");
        }

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, userId)
        );

        if (merchant == null
                || !"APPROVED".equals(merchant.getAuditStatus())) {
            throw new ForbiddenException("商家尚未审核通过");
        }

        return productMapper.selectList(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getMerchantId, merchant.getId())
                        .eq(Product::getDeleted, 0)
                        .orderByDesc(Product::getCreatedAt)
        );
    }

    /**
     * 商品参数校验
     */
    private void validateRequest(ProductCreateRequest request) {

        if (request == null) {
            throw new BusinessException("商品信息不能为空");
        }

        if (request.getName() == null
                || request.getName().trim().isEmpty()) {
            throw new BusinessException("商品名称不能为空");
        }

        if (request.getName().trim().length() > MAX_NAME_LENGTH) {
            throw new BusinessException("商品名称不能超过150个字符");
        }

        // 描述允许为空，但不能超过 TEXT 字段的 65535 字节
        if (request.getDescription() != null
                && request.getDescription()
                        .getBytes(StandardCharsets.UTF_8).length
                        > MAX_DESCRIPTION_BYTES) {
            throw new BusinessException(
                    "商品描述过长，最多支持65535字节");
        }

        // 成色不能为空，去除首尾空白后不能超过 varchar(30)
        if (request.getConditionLevel() == null
                || request.getConditionLevel().trim().isEmpty()) {
            throw new BusinessException("商品成色不能为空");
        }

        String conditionLevel = request.getConditionLevel().trim();

        if (conditionLevel.length() > MAX_CONDITION_LENGTH) {
            throw new BusinessException("商品成色不能超过30个字符");
        }

        // 统一保存去除首尾空白后的成色值
        request.setConditionLevel(conditionLevel);

        if (request.getPrice() == null
                || request.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("商品价格必须大于0");
        }

        // 不允许依赖数据库对超出精度的小数进行四舍五入
        if (request.getPrice().stripTrailingZeros().scale()
                > MAX_PRICE_SCALE) {
            throw new BusinessException("商品价格最多保留2位小数");
        }

        if (request.getPrice().compareTo(MAX_PRICE) > 0) {
            throw new BusinessException("商品价格不能超过99999999.99");
        }

        // 原价可为空；只用于展示，不得低于当前销售价，也不参与金额计算
        if (request.getOriginalPrice() != null) {

            if (request.getOriginalPrice().stripTrailingZeros().scale()
                    > MAX_PRICE_SCALE) {
                throw new BusinessException("商品原价最多保留2位小数");
            }

            if (request.getOriginalPrice().compareTo(MAX_PRICE) > 0) {
                throw new BusinessException("商品原价不能超过99999999.99");
            }

            if (request.getOriginalPrice()
                    .compareTo(request.getPrice()) < 0) {
                throw new BusinessException("商品原价不能小于当前销售价格");
            }
        }

        // 尺寸可为空，空白按 null 保存，去除首尾空白后不能超过 varchar(100)
        request.setSize(normalizeSize(request.getSize()));

        if (request.getStock() == null || request.getStock() < 0) {
            throw new BusinessException("商品库存不能小于0");
        }

        if (request.getNegotiable() == null) {
            request.setNegotiable(0);
        }

        if (request.getNegotiable() != 0
                && request.getNegotiable() != 1) {
            throw new BusinessException("是否议价只能填写0或1");
        }

        if (request.getImageUrls() != null) {

            if (request.getImageUrls().size() > 10) {
                throw new BusinessException("商品图片最多上传10张");
            }

            for (String url : request.getImageUrls()) {
                if (url == null || url.trim().isEmpty()
                        || url.trim().length() > MAX_IMAGE_URL_LENGTH) {
                    throw new BusinessException(
                            "商品图片地址不能为空且不能超过500个字符");
                }
            }
        }
    }

    /**
     * 尺寸可为空：null/空白按 null 保存，超长直接拒绝。
     */
    private static String normalizeSize(String size) {

        if (size == null) {
            return null;
        }

        String trimmed = size.trim();

        if (trimmed.isEmpty()) {
            return null;
        }

        if (trimmed.length() > MAX_SIZE_LENGTH) {
            throw new BusinessException("商品尺寸不能超过100个字符");
        }

        return trimmed;
    }

    /**
     * 管理员查询待审核商品
     */
    public List<Product> getPendingProducts(String token) {

        // 验证管理员身份
        Long adminId = jwtUtil.getUserId(token);

        if (adminId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User admin = userMapper.selectById(adminId);

        if (admin == null) {
            throw new UnauthorizedException("登录用户不存在");
        }

        if (!"ADMIN".equals(admin.getRole())
                || !"ACTIVE".equals(admin.getStatus())) {
            throw new ForbiddenException("无权查看待审核商品");
        }

        List<Product> products = productMapper.selectList(
                new LambdaQueryWrapper<Product>()
                        .eq(Product::getStatus, "PENDING")
                        .eq(Product::getDeleted, 0)
                        .orderByAsc(Product::getCreatedAt)
        );

        // 一次批量查询本次待审核商品的图片，避免逐条查询造成 N+1
        List<Long> productIds = new ArrayList<>();

        for (Product product : products) {
            productIds.add(product.getId());
        }

        Map<Long, List<String>> imageUrlMap = new HashMap<>();

        if (!productIds.isEmpty()) {

            List<ProductImage> images = productImageMapper.selectList(
                    new LambdaQueryWrapper<ProductImage>()
                            .in(ProductImage::getProductId, productIds)
                            .orderByAsc(ProductImage::getProductId)
                            .orderByAsc(ProductImage::getSortOrder)
                            .orderByAsc(ProductImage::getId)
            );

            for (ProductImage image : images) {
                imageUrlMap
                        .computeIfAbsent(
                                image.getProductId(),
                                key -> new ArrayList<>())
                        .add(image.getImageUrl());
            }
        }

        for (Product product : products) {

            List<String> imageUrls = imageUrlMap.get(product.getId());

            if (imageUrls == null) {
                imageUrls = new ArrayList<>();
            }

            product.setImageUrls(imageUrls);
        }

        return products;
    }

    /**
     * 管理员审核商品
     */
    @Transactional(rollbackFor = Exception.class)
    public void auditProduct(
            String token,
            Long productId,
            String auditStatus,
            String auditRemark) {

        // 1. 验证管理员身份
        Long adminId = jwtUtil.getUserId(token);

        if (adminId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User admin = userMapper.selectById(adminId);

        if (admin == null) {
            throw new UnauthorizedException("登录用户不存在");
        }

        if (!"ADMIN".equals(admin.getRole())
                || !"ACTIVE".equals(admin.getStatus())) {
            throw new ForbiddenException("无权审核商品");
        }

        // 2. 检查审核结果
        if (!"APPROVED".equals(auditStatus)
                && !"REJECTED".equals(auditStatus)) {
            throw new BusinessException(
                    "审核状态只能是 APPROVED 或 REJECTED");
        }

        // 审核备注允许为空，但不能超过 varchar(500)
        if (auditRemark != null
                && auditRemark.length() > MAX_AUDIT_REMARK_LENGTH) {
            throw new BusinessException("审核备注不能超过500个字符");
        }

        // 3. 查询商品
        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        if (!"PENDING".equals(product.getStatus())) {
            throw new BusinessException(
                    "该商品不是待审核状态，不能重复审核");
        }

        // 4. 条件更新：只有状态仍为 PENDING 时才能审核成功
        //    并发审核时只有一个请求能取得审核权，其余影响行数为 0
        int updated = productMapper.auditPendingProduct(
                productId, auditStatus);

        if (updated != 1) {
            throw new BusinessException(
                    "商品已被审核或当前状态不允许审核");
        }

        // 5. 创建审核记录
        ProductAudit audit = new ProductAudit();
        audit.setProductId(productId);
        audit.setAuditStatus(auditStatus);
        audit.setAuditRemark(auditRemark);
        audit.setAuditorId(adminId);
        audit.setAuditTime(LocalDateTime.now());
        audit.setCreatedAt(LocalDateTime.now());

        productAuditMapper.insert(audit);
    }

    /**
     * 查询当前用户对应的已审核商家
     */
    private Merchant getApprovedMerchant(String token) {

        Long userId = jwtUtil.getUserId(token);

        if (userId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new UnauthorizedException("登录用户不存在");
        }

        if (!"USER".equals(user.getRole())
                || !"ACTIVE".equals(user.getStatus())) {
            throw new ForbiddenException("当前用户无权操作商品");
        }

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, userId)
        );

        if (merchant == null) {
            throw new BusinessException("当前用户尚未申请商家");
        }

        if (!"APPROVED".equals(merchant.getAuditStatus())) {
            throw new BusinessException("商家尚未审核通过");
        }

        return merchant;
    }

    /**
     * 商家修改自己的商品
     * 修改后重新进入待审核状态
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateProduct(
            String token,
            Long productId,
            ProductCreateRequest request) {

        validateRequest(request);

        Merchant merchant = getApprovedMerchant(token);

        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        if (!merchant.getId().equals(product.getMerchantId())) {
            throw new ForbiddenException("不能修改其他商家的商品");
        }

        if ("ON_SALE".equals(product.getStatus())) {
            throw new BusinessException("请先将商品下架，再进行修改");
        }

        // 检查分类：历史商品保持原停用分类时允许提交，
        // 只有切换分类时才要求目标分类存在且处于启用状态
        if (request.getCategoryId() != null) {
            Category category = categoryMapper.selectById(
                    request.getCategoryId()
            );

            boolean keepOriginalCategory = request.getCategoryId()
                    .equals(product.getCategoryId());

            if (category == null
                    || (!keepOriginalCategory
                        && (category.getStatus() == null
                            || category.getStatus() != 1))) {
                throw new BusinessException("商品分类不存在或已停用");
            }
        }

        product.setCategoryId(request.getCategoryId());
        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setPrice(request.getPrice());
        product.setOriginalPrice(request.getOriginalPrice());
        product.setStock(request.getStock());
        product.setConditionLevel(request.getConditionLevel());
        product.setSize(request.getSize());
        product.setNegotiable(request.getNegotiable());

        // 修改后需要管理员重新审核
        product.setStatus("PENDING");

        productMapper.updateById(product);

        // MyBatis-Plus 默认不更新 null 字段，显式写入以支持清空原价与尺寸
        productMapper.update(null,
                new LambdaUpdateWrapper<Product>()
                        .eq(Product::getId, productId)
                        .set(Product::getOriginalPrice,
                                request.getOriginalPrice())
                        .set(Product::getSize, request.getSize()));

        // 替换原有图片
        productImageMapper.delete(
                new LambdaQueryWrapper<ProductImage>()
                        .eq(ProductImage::getProductId, productId)
        );

        List<String> imageUrls = request.getImageUrls();

        if (imageUrls != null) {
            for (int i = 0; i < imageUrls.size(); i++) {
                ProductImage image = new ProductImage();
                image.setProductId(productId);
                image.setImageUrl(imageUrls.get(i).trim());
                image.setSortOrder(i);
                productImageMapper.insert(image);
            }
        }

        // 记录本次重新提交审核
        ProductAudit audit = new ProductAudit();
        audit.setProductId(productId);
        audit.setAuditStatus("PENDING");
        audit.setAuditRemark("商品修改后重新提交审核");
        audit.setCreatedAt(LocalDateTime.now());

        productAuditMapper.insert(audit);
    }

    /**
     * 商家删除自己的商品
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteProduct(String token, Long productId) {

        Merchant merchant = getApprovedMerchant(token);

        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        if (!merchant.getId().equals(product.getMerchantId())) {
            throw new ForbiddenException("不能删除其他商家的商品");
        }

        if ("ON_SALE".equals(product.getStatus())) {
            throw new BusinessException("请先将商品下架，再删除商品");
        }

        // 软删除：只标记商品，保留图片、审核历史、购物车和历史订单
        // 条件更新保证并发上架时不会把在售商品置为已删除
        int updated = productMapper.softDeleteProduct(
                productId, merchant.getId());

        if (updated != 1) {

            Product latest = productMapper.selectById(productId);

            if (latest == null || isDeleted(latest)) {
                throw new NotFoundException("商品不存在");
            }

            throw new BusinessException(
                    "商品当前状态不允许删除，请刷新后重试");
        }
    }

    /**
     * 商家上架商品
     */
    @Transactional(rollbackFor = Exception.class)
    public void putOnSale(String token, Long productId) {

        Merchant merchant = getApprovedMerchant(token);

        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        if (!merchant.getId().equals(product.getMerchantId())) {
            throw new ForbiddenException("不能操作其他商家的商品");
        }

        if (!"APPROVED".equals(product.getStatus())
                && !"OFF_SALE".equals(product.getStatus())) {
            throw new BusinessException("只有审核通过或已下架的商品才能上架");
        }

        if (product.getStock() == null || product.getStock() <= 0) {
            throw new BusinessException("商品库存不足，不能上架");
        }

        // 条件更新：并发删除后不会把已删除商品重新上架
        int updated = productMapper.putOnSaleProduct(productId);

        if (updated != 1) {

            Product latest = productMapper.selectById(productId);

            if (latest == null || isDeleted(latest)) {
                throw new NotFoundException("商品不存在");
            }

            throw new BusinessException(
                    "商品当前状态不允许上架，请刷新后重试");
        }
    }

    /**
     * 商家下架商品
     */
    @Transactional(rollbackFor = Exception.class)
    public void takeOffSale(String token, Long productId) {

        Merchant merchant = getApprovedMerchant(token);

        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        if (!merchant.getId().equals(product.getMerchantId())) {
            throw new ForbiddenException("不能操作其他商家的商品");
        }

        if (!"ON_SALE".equals(product.getStatus())) {
            throw new BusinessException("该商品当前并未上架");
        }

        int updated = productMapper.takeOffSaleProduct(productId);

        if (updated != 1) {

            Product latest = productMapper.selectById(productId);

            if (latest == null || isDeleted(latest)) {
                throw new NotFoundException("商品不存在");
            }

            throw new BusinessException(
                    "商品当前状态不允许下架，请刷新后重试");
        }
    }
        /**
     * 买家分页查询正在出售的商品
     * 支持分类、关键词、成色筛选，以及价格、销量、好评率排序；
     * 分页由数据库 COUNT + LIMIT 完成，排序先于分页生效。
     */
    public ProductPageResponse getOnSaleProducts(
            Long categoryId,
            String keyword,
            String conditionLevel,
            String sort,
            Integer page,
            Integer size) {

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        if (pageNo < 1) {
            throw new BusinessException("页码必须大于等于1");
        }

        if (pageSize < 1) {
            throw new BusinessException("每页数量必须大于等于1");
        }

        if (pageSize > 100) {
            throw new BusinessException("每页数量不能超过100");
        }

        return queryOnSalePage(
                null, categoryId, keyword, conditionLevel, sort, pageNo, pageSize);
    }

    /**
     * 统计商家在售商品数量（与店铺“在售商品”分页保持一致：排除库存为 0 的已售出商品）。
     */
    public long countOnSaleProducts(Long merchantId) {

        return productMapper.selectCount(
                buildOnSaleWrapper(merchantId, null, null, null)
                        .gt(Product::getStock, 0));
    }

    /**
     * 店铺主页按商品状态分页：ON_SALE（在售且有库存）、
     * SOLD（在售但库存为 0，视为已售出）、OFF_SALE（已下架）。
     * 只返回未删除商品，商家审核状态由 ShopService 前置校验。
     */
    public ProductPageResponse getShopProductsByStatus(
            Long merchantId,
            String status,
            Integer page,
            Integer size) {

        String normalized = status == null || status.trim().isEmpty()
                ? "ON_SALE"
                : status.trim().toUpperCase(Locale.ROOT);

        if (!SHOP_PRODUCT_STATUSES.contains(normalized)) {
            throw new BusinessException("不支持的商品状态筛选");
        }

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null || size < 1
                ? 10
                : Math.min(size, 50);

        if (pageNo < 1) {
            throw new BusinessException("页码必须大于等于1");
        }

        LambdaQueryWrapper<Product> countWrapper =
                buildShopStatusWrapper(merchantId, normalized);

        long total = productMapper.selectCount(countWrapper);

        long totalPages = total == 0
                ? 0
                : (total + pageSize - 1) / pageSize;

        List<Map<String, Object>> records = new ArrayList<>();

        if (total > 0 && pageNo <= totalPages) {

            LambdaQueryWrapper<Product> wrapper =
                    buildShopStatusWrapper(merchantId, normalized);

            wrapper.orderByDesc(Product::getCreatedAt)
                    .orderByDesc(Product::getId);

            long offset = (long) (pageNo - 1) * pageSize;

            wrapper.last("LIMIT " + offset + ", " + pageSize);

            records = toProductRecords(productMapper.selectList(wrapper));
        }

        return new ProductPageResponse(
                pageNo, pageSize, total, totalPages, records);
    }

    private LambdaQueryWrapper<Product> buildShopStatusWrapper(
            Long merchantId,
            String status) {

        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();

        wrapper.eq(Product::getMerchantId, merchantId);
        wrapper.eq(Product::getDeleted, 0);

        if ("SOLD".equals(status)) {
            wrapper.eq(Product::getStatus, "ON_SALE");
            wrapper.le(Product::getStock, 0);
        } else {
            wrapper.eq(Product::getStatus, status);

            if ("ON_SALE".equals(status)) {
                wrapper.gt(Product::getStock, 0);
            }
        }

        return wrapper;
    }

    /**
     * 批量补全当前页商品的图片，避免 N+1。
     */
    private List<Map<String, Object>> toProductRecords(List<Product> products) {

        List<Long> productIds = new ArrayList<>();

        for (Product product : products) {
            productIds.add(product.getId());
        }

        Map<Long, List<String>> imageUrlMap = new HashMap<>();

        if (!productIds.isEmpty()) {

            List<ProductImage> images = productImageMapper.selectList(
                    new LambdaQueryWrapper<ProductImage>()
                            .in(ProductImage::getProductId, productIds)
                            .orderByAsc(ProductImage::getProductId)
                            .orderByAsc(ProductImage::getSortOrder)
                            .orderByAsc(ProductImage::getId)
            );

            for (ProductImage image : images) {
                imageUrlMap
                        .computeIfAbsent(
                                image.getProductId(),
                                key -> new ArrayList<>())
                        .add(image.getImageUrl());
            }
        }

        List<Map<String, Object>> records = new ArrayList<>();

        for (Product product : products) {

            List<String> imageUrls = imageUrlMap.get(product.getId());

            if (imageUrls == null) {
                imageUrls = new ArrayList<>();
            }

            Map<String, Object> item = new HashMap<>();
            item.put("product", product);
            item.put("imageUrls", imageUrls);

            records.add(item);
        }

        return records;
    }

    /**
     * 在售商品分页公共实现：COUNT + LIMIT 均在数据库完成，
     * 排序先于分页生效；图片一次批量查询，无 N+1。
     */
    private ProductPageResponse queryOnSalePage(
            Long merchantId,
            Long categoryId,
            String keyword,
            String conditionLevel,
            String sort,
            int pageNo,
            int pageSize) {

        long total = productMapper.selectCount(
                buildOnSaleWrapper(merchantId, categoryId, keyword, conditionLevel)
        );

        long totalPages = total == 0
                ? 0
                : (total + pageSize - 1) / pageSize;

        List<Map<String, Object>> records = new ArrayList<>();

        // 超出总页数时直接返回空列表
        if (total > 0 && pageNo <= totalPages) {

            LambdaQueryWrapper<Product> wrapper = buildOnSaleWrapper(
                    merchantId, categoryId, keyword, conditionLevel);

            // 白名单之外的值一律回退到默认排序，不拼接用户原始输入
            String normalizedSort = normalizeSort(sort);

            long offset = (long) (pageNo - 1) * pageSize;

            if ("rating_desc".equals(normalizedSort)) {
                wrapper.last(RATING_DESC_ORDER_SQL
                        + " LIMIT " + offset + ", " + pageSize);
            } else {
                applySort(wrapper, normalizedSort);
                wrapper.last("LIMIT " + offset + ", " + pageSize);
            }

            List<Product> products = productMapper.selectList(wrapper);

            // 一次批量查询当前页所有商品的图片，避免逐条查询造成的 N+1
            List<Long> productIds = new ArrayList<>();

            for (Product product : products) {
                productIds.add(product.getId());
            }

            Map<Long, List<String>> imageUrlMap = new HashMap<>();

            if (!productIds.isEmpty()) {

                List<ProductImage> images = productImageMapper.selectList(
                        new LambdaQueryWrapper<ProductImage>()
                                .in(ProductImage::getProductId, productIds)
                                .orderByAsc(ProductImage::getProductId)
                                .orderByAsc(ProductImage::getSortOrder)
                                .orderByAsc(ProductImage::getId)
                );

                for (ProductImage image : images) {
                    imageUrlMap
                            .computeIfAbsent(
                                    image.getProductId(),
                                    key -> new ArrayList<>())
                            .add(image.getImageUrl());
                }
            }

            for (Product product : products) {

                List<String> imageUrls = imageUrlMap.get(product.getId());

                if (imageUrls == null) {
                    imageUrls = new ArrayList<>();
                }

                Map<String, Object> item = new HashMap<>();
                item.put("product", product);
                item.put("imageUrls", imageUrls);

                records.add(item);
            }
        }

        return new ProductPageResponse(
                pageNo, pageSize, total, totalPages, records);
    }

    /**
     * 构建公开商品查询条件（只包含已上架商品）
     */
    private LambdaQueryWrapper<Product> buildOnSaleWrapper(
            Long categoryId,
            String keyword,
            String conditionLevel) {

        return buildOnSaleWrapper(null, categoryId, keyword, conditionLevel);
    }

    /**
     * 构建公开商品查询条件；merchantId 非空时在 SQL 条件中限定商家。
     */
    private LambdaQueryWrapper<Product> buildOnSaleWrapper(
            Long merchantId,
            Long categoryId,
            String keyword,
            String conditionLevel) {

        LambdaQueryWrapper<Product> wrapper =
                new LambdaQueryWrapper<>();

        // 只查询已经上架且未删除的商品
        wrapper.eq(Product::getStatus, "ON_SALE");
        wrapper.eq(Product::getDeleted, 0);

        // 按商家筛选（店铺主页）
        if (merchantId != null) {
            wrapper.eq(Product::getMerchantId, merchantId);
        }

        // 按分类筛选
        if (categoryId != null) {
            wrapper.eq(Product::getCategoryId, categoryId);
        }

        // 按商品名称关键词搜索
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(Product::getName, keyword.trim());
        }

        // 按商品成色筛选
        if (conditionLevel != null
                && !conditionLevel.trim().isEmpty()) {
            wrapper.eq(
                    Product::getConditionLevel,
                    conditionLevel.trim()
            );
        }

        return wrapper;
    }

    /**
     * 排序参数白名单归一化；null、空白和未知值均返回 null（默认排序）。
     */
    private String normalizeSort(String sort) {

        if (sort == null) {
            return null;
        }

        String normalized = sort.trim().toLowerCase(Locale.ROOT);

        return SUPPORTED_SORTS.contains(normalized) ? normalized : null;
    }

    /**
     * 应用价格、销量排序；默认排序保持原有“创建时间倒序”。
     * 所有分支都追加 id 作为唯一次级排序，保证翻页稳定。
     */
    private void applySort(
            LambdaQueryWrapper<Product> wrapper,
            String sort) {

        if ("price_asc".equals(sort)) {
            wrapper.orderByAsc(Product::getPrice)
                    .orderByDesc(Product::getId);
        } else if ("price_desc".equals(sort)) {
            wrapper.orderByDesc(Product::getPrice)
                    .orderByDesc(Product::getId);
        } else if ("sales_desc".equals(sort)) {
            wrapper.orderByDesc(Product::getSales)
                    .orderByDesc(Product::getId);
        } else {
            wrapper.orderByDesc(Product::getCreatedAt)
                    .orderByDesc(Product::getId);
        }
    }

    /**
     * 买家查询商品详情：允许在售（含已售罄）与已下架商品，
     * 但商品所属商家必须审核通过；购买限制仍由购物车/订单接口校验。
     */
    public Map<String, Object> getPublicProductDetail(Long productId) {

        Product product = productMapper.selectById(productId);

        if (product == null || isDeleted(product)) {
            throw new NotFoundException("商品不存在");
        }

        String status = product.getStatus();

        if (!"ON_SALE".equals(status) && !"OFF_SALE".equals(status)) {
            throw new NotFoundException("商品不存在或当前不可查看");
        }

        Merchant merchant = merchantMapper.selectById(product.getMerchantId());

        if (merchant == null
                || !"APPROVED".equals(merchant.getAuditStatus())) {
            throw new NotFoundException("商品不存在或当前不可查看");
        }

        List<ProductImage> images =
                productImageMapper.selectList(
                        new LambdaQueryWrapper<ProductImage>()
                                .eq(
                                        ProductImage::getProductId,
                                        productId
                                )
                                .orderByAsc(ProductImage::getSortOrder)
                );

        List<String> imageUrls = new ArrayList<>();

        for (ProductImage image : images) {
            imageUrls.add(image.getImageUrl());
        }

        Map<String, Object> result = new HashMap<>();
        result.put("product", product);
        result.put("imageUrls", imageUrls);

        return result;
    }

    /**
     * 是否已被软删除
     */
    private boolean isDeleted(Product product) {
        return product.getDeleted() != null
                && product.getDeleted() == 1;
    }
}
