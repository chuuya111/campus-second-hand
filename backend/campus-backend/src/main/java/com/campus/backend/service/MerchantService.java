
package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.backend.dto.AdminMerchantPageResponse;
import com.campus.backend.dto.AdminMerchantResponse;
import com.campus.backend.dto.MerchantApplyRequest;
import com.campus.backend.dto.MerchantLevelHistoryPageResponse;
import com.campus.backend.dto.MerchantLevelHistoryResponse;
import com.campus.backend.dto.MerchantLevelUpdateRequest;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantLevelHistory;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.MerchantLevelHistoryMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
public class MerchantService {

    /** 五级商家等级与手续费率固定映射（0.1% / 0.2% / 0.5% / 0.75% / 1%） */
    private static final Map<Integer, BigDecimal> LEVEL_FEE_RATES = Map.of(
            1, new BigDecimal("0.0010"),
            2, new BigDecimal("0.0020"),
            3, new BigDecimal("0.0050"),
            4, new BigDecimal("0.0075"),
            5, new BigDecimal("0.0100")
    );

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private final MerchantMapper merchantMapper;
    private final MerchantLevelHistoryMapper merchantLevelHistoryMapper;
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final FileUploadService fileUploadService;
    private final AdminService adminService;

    public MerchantService(
            MerchantMapper merchantMapper,
            MerchantLevelHistoryMapper merchantLevelHistoryMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil,
            FileUploadService fileUploadService,
            AdminService adminService) {

        this.merchantMapper = merchantMapper;
        this.merchantLevelHistoryMapper = merchantLevelHistoryMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
        this.fileUploadService = fileUploadService;
        this.adminService = adminService;
    }

    /**
     * 根据商家等级返回固定手续费率。
     *
     * @throws IllegalArgumentException 等级不在 1-5 范围
     */
    public static BigDecimal feeRateForLevel(Integer level) {

        if (level == null || !LEVEL_FEE_RATES.containsKey(level)) {
            throw new IllegalArgumentException("商家等级只能为1到5级");
        }

        return LEVEL_FEE_RATES.get(level);
    }

    // 验证普通用户身份
    private User checkUser(String token) {

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("请先登录");
        }

        try {
            Long userId = jwtUtil.getUserId(token);
            User user = userMapper.selectById(userId);

            if (user == null
                    || !"USER".equals(user.getRole())
                    || !"ACTIVE".equals(user.getStatus())) {
                throw new IllegalArgumentException("当前用户无权申请商家");
            }

            return user;

        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("登录凭证无效或已过期");
        }
    }

    // 提交商家入驻申请
    @Transactional
    public Merchant apply(String token, MerchantApplyRequest request) {

        User user = checkUser(token);

        if (request == null
                || request.getShopName() == null
                || request.getShopName().isBlank()) {
            throw new IllegalArgumentException("店铺名称不能为空");
        }

        if (request.getShopName().trim().length() > 100) {
            throw new IllegalArgumentException("店铺名称不能超过100个字符");
        }

        if (request.getIdCardImage() != null
                && request.getIdCardImage().length() > 500) {
            throw new IllegalArgumentException("身份证图片地址过长");
        }

        if (request.getBusinessLicenseImage() != null
                && request.getBusinessLicenseImage().length() > 500) {
            throw new IllegalArgumentException("营业执照图片地址过长");
        }

        // 图片必须是真实上传得到的文件，拒绝手工填写的外部图片 URL
        if (!fileUploadService.isUploadedFile(request.getIdCardImage())) {
            throw new IllegalArgumentException(
                    "身份证图片无效，请先通过上传接口上传"
            );
        }

        if (!fileUploadService.isUploadedFile(
                request.getBusinessLicenseImage())) {
            throw new IllegalArgumentException(
                    "营业执照图片无效，请先通过上传接口上传"
            );
        }

        // 查询该用户是否已经申请过
        Merchant existing = merchantMapper.selectOne(
                new QueryWrapper<Merchant>()
                        .eq("user_id", user.getId())
        );

        if (existing != null) {

            if (!"REJECTED".equals(existing.getAuditStatus())) {
                throw new IllegalArgumentException(
                        "你已经提交过商家申请，不能重复申请"
                );
            }

            // 被拒绝的申请允许修改资料后重新提交
            applyFields(existing, request, user);
            existing.setAuditStatus("PENDING");

            merchantMapper.updateById(existing);

            return existing;
        }

        Merchant merchant = new Merchant();

        merchant.setUserId(user.getId());
        applyFields(merchant, request, user);

        merchant.setLevel(1);
        merchant.setFeeRate(new BigDecimal("0.0010"));
        merchant.setSatisfactionRate(new BigDecimal("0.00"));
        merchant.setAuditStatus("PENDING");

        merchantMapper.insert(merchant);

        return merchant;
    }

    /**
     * 写入商家申请资料字段（新申请与驳回后重新申请共用）。
     */
    private void applyFields(
            Merchant merchant,
            MerchantApplyRequest request,
            User user) {

        merchant.setShopName(request.getShopName().trim());
        merchant.setShopDescription(
                request.getShopDescription() == null
                        ? null
                        : request.getShopDescription().trim()
        );
        merchant.setIdCardImage(request.getIdCardImage().trim());
        merchant.setBusinessLicenseImage(
                request.getBusinessLicenseImage().trim()
        );
        merchant.setRealName(
                request.getRealName() == null
                        ? user.getRealName()
                        : request.getRealName().trim()
        );
        merchant.setGender(request.getGender());
        merchant.setPhone(
                request.getPhone() == null
                        ? null
                        : request.getPhone().trim()
        );
        merchant.setBankAccount(
                request.getBankAccount() == null
                        ? null
                        : request.getBankAccount().trim()
        );
    }

    // 查询当前用户自己的商家申请
    public Merchant getMyApplication(String token) {

        User user = checkUser(token);

        return merchantMapper.selectOne(
                new QueryWrapper<Merchant>()
                        .eq("user_id", user.getId())
        );
    }

    // 查询待审核商家
    public List<Merchant> getPendingMerchants() {

        return merchantMapper.selectList(
                new QueryWrapper<Merchant>()
                        .eq("audit_status", "PENDING")
                        .orderByAsc("id")
        );
    }

    // 管理员审核商家
    @Transactional
    public void auditMerchant(Long merchantId, String status) {

        if (!"APPROVED".equals(status)
                && !"REJECTED".equals(status)) {
            throw new IllegalArgumentException("商家审核状态不正确");
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new IllegalArgumentException("商家申请不存在");
        }

        if (!"PENDING".equals(merchant.getAuditStatus())) {
            throw new IllegalArgumentException("该商家已经审核过");
        }

        merchant.setAuditStatus(status);

        merchantMapper.updateById(merchant);
    }

    // ==================== A8 管理员商家等级管理 ====================

    /**
     * 管理员分页查询商家，支持名称/关联用户、等级、状态筛选。
     */
    public AdminMerchantPageResponse listMerchants(
            String authorization,
            String keyword,
            Integer level,
            String status,
            Integer page,
            Integer size) {

        adminService.requireAdmin(authorization);

        String normalizedKeyword = keyword == null || keyword.isBlank()
                ? null
                : keyword.trim();

        if (level != null && (level < 1 || level > 5)) {
            throw new IllegalArgumentException("商家等级只能为1到5级");
        }

        String normalizedStatus = normalizeAuditStatus(status);

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<AdminMerchantResponse> list = merchantMapper.selectAdminMerchants(
                normalizedKeyword,
                level,
                normalizedStatus,
                offset,
                normalizedSize
        );

        long total = merchantMapper.countAdminMerchants(
                normalizedKeyword,
                level,
                normalizedStatus
        );

        AdminMerchantPageResponse response = new AdminMerchantPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        response.setTotalPages(totalPages(total, normalizedSize));

        return response;
    }

    /**
     * 管理员手动调整商家等级。
     *
     * <p>费率由等级映射计算，不接受前端传入；等级与费率在同一事务更新，
     * 等级真正变化时才写入历史。历史结算快照不在本方法修改范围内。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public AdminMerchantResponse changeLevel(
            String authorization,
            Long merchantId,
            MerchantLevelUpdateRequest request) {

        User admin = adminService.requireAdmin(authorization);

        if (merchantId == null) {
            throw new IllegalArgumentException("商家ID不能为空");
        }

        if (request == null || request.getLevel() == null) {
            throw new IllegalArgumentException("请选择商家等级");
        }

        int targetLevel = request.getLevel();
        BigDecimal targetFeeRate = feeRateForLevel(targetLevel);

        String reason = request.getReason() == null
                ? null
                : request.getReason().trim();

        if (reason == null || reason.isEmpty()) {
            throw new IllegalArgumentException("请填写调整原因");
        }

        if (reason.length() > 255) {
            throw new IllegalArgumentException("调整原因不能超过255个字");
        }

        Merchant merchant = merchantMapper.selectById(merchantId);

        if (merchant == null) {
            throw new IllegalArgumentException("商家不存在");
        }

        int oldLevel = merchant.getLevel() == null ? 1 : merchant.getLevel();

        // 等级未变化时不更新、不产生无意义的变更记录
        if (oldLevel == targetLevel) {
            return merchantMapper.selectAdminMerchantById(merchantId);
        }

        BigDecimal oldFeeRate = merchant.getFeeRate() == null
                ? feeRateForLevel(oldLevel)
                : merchant.getFeeRate();

        merchant.setLevel(targetLevel);
        merchant.setFeeRate(targetFeeRate);
        merchantMapper.updateById(merchant);

        MerchantLevelHistory history = new MerchantLevelHistory();
        history.setMerchantId(merchantId);
        history.setOldLevel(oldLevel);
        history.setNewLevel(targetLevel);
        history.setOldFeeRate(oldFeeRate);
        history.setNewFeeRate(targetFeeRate);
        history.setOperatorId(admin.getId());
        history.setChangeType("MANUAL");
        history.setReason(reason);
        history.setCreatedAt(LocalDateTime.now());

        merchantLevelHistoryMapper.insert(history);

        return merchantMapper.selectAdminMerchantById(merchantId);
    }

    /**
     * 管理员查询商家等级调整历史。
     */
    public MerchantLevelHistoryPageResponse getLevelHistory(
            String authorization,
            Long merchantId,
            Integer page,
            Integer size) {

        adminService.requireAdmin(authorization);

        if (merchantId == null) {
            throw new IllegalArgumentException("商家ID不能为空");
        }

        if (merchantMapper.selectById(merchantId) == null) {
            throw new IllegalArgumentException("商家不存在");
        }

        int normalizedPage = normalizePage(page);
        int normalizedSize = normalizeSize(size);
        long offset = (long) (normalizedPage - 1) * normalizedSize;

        List<MerchantLevelHistoryResponse> list =
                merchantLevelHistoryMapper.selectByMerchantId(
                        merchantId, offset, normalizedSize);

        long total = merchantLevelHistoryMapper.countByMerchantId(merchantId);

        MerchantLevelHistoryPageResponse response =
                new MerchantLevelHistoryPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(normalizedPage);
        response.setSize(normalizedSize);
        response.setTotalPages(totalPages(total, normalizedSize));

        return response;
    }

    private String normalizeAuditStatus(String status) {

        if (status == null || status.isBlank()) {
            return null;
        }

        String normalized = status.trim().toUpperCase();

        if (!"PENDING".equals(normalized)
                && !"APPROVED".equals(normalized)
                && !"REJECTED".equals(normalized)) {
            throw new IllegalArgumentException("商家状态不正确");
        }

        return normalized;
    }

    private int normalizePage(Integer page) {

        return page == null || page < 1 ? 1 : page;
    }

    private int normalizeSize(Integer size) {

        if (size == null || size < 1) {
            return DEFAULT_PAGE_SIZE;
        }

        return Math.min(size, MAX_PAGE_SIZE);
    }

    private int totalPages(long total, int size) {

        return total == 0 ? 0 : (int) ((total + size - 1) / size);
    }
}
