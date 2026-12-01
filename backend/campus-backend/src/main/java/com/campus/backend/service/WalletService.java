
package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.AdminRechargeRequest;
import com.campus.backend.dto.WalletRecordPageResponse;
import com.campus.backend.dto.WalletRecordResponse;
import com.campus.backend.dto.WalletResponse;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class WalletService {

    // 模拟充值单次上限：10000 元
    private static final BigDecimal MAX_RECHARGE_AMOUNT =
            new BigDecimal("10000.00");

    private static final String RECORD_TYPE_ADMIN_RECHARGE = "ADMIN_RECHARGE";

    private static final String ADMIN_RECHARGE_PREFIX = "ADMIN-RECHARGE-";

    private final WalletMapper walletMapper;
    private final WalletRecordMapper walletRecordMapper;
    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;

    public WalletService(
            WalletMapper walletMapper,
            WalletRecordMapper walletRecordMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil) {

        this.walletMapper = walletMapper;
        this.walletRecordMapper = walletRecordMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 查询当前用户钱包，首次访问时自动初始化
     */
    @Transactional(rollbackFor = Exception.class)
    public WalletResponse getWallet(String token) {

        Long userId = getCurrentUserId(token);

        Wallet wallet = getOrCreateWallet(userId);

        return toResponse(wallet);
    }

    /**
     * 管理员指定用户充值。
     *
     * <p>权限、目标用户、金额、幂等请求号在同一事务内校验；钱包余额和充值流水
     * 要么同时成功，要么同时回滚。普通用户不存在任何自助充值入口。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public WalletResponse adminRecharge(
            User admin,
            AdminRechargeRequest request) {

        if (admin == null
                || !"ADMIN".equals(admin.getRole())
                || !"ACTIVE".equals(admin.getStatus())) {
            throw new ForbiddenException("没有管理员权限");
        }

        if (request == null) {
            throw new IllegalArgumentException("充值请求不能为空");
        }

        Long targetUserId = request.getTargetUserId();

        if (targetUserId == null) {
            throw new IllegalArgumentException("目标用户ID不能为空");
        }

        BigDecimal amount = request.getAmount();

        validateRechargeAmount(amount);

        String requestNo = request.getRequestNo() == null
                ? null
                : request.getRequestNo().trim();

        if (requestNo == null
                || !requestNo.matches("^[A-Za-z0-9_-]{8,40}$")) {
            throw new IllegalArgumentException(
                    "充值请求号必须为8-40位字母、数字、下划线或短横线"
            );
        }

        User targetUser = userMapper.selectById(targetUserId);

        if (targetUser == null) {
            throw new IllegalArgumentException("目标用户不存在");
        }

        if (!"ACTIVE".equals(targetUser.getStatus())) {
            throw new IllegalArgumentException("目标用户状态异常，无法充值");
        }

        String businessNo = ADMIN_RECHARGE_PREFIX + requestNo;

        // 确保钱包存在，并锁定钱包行，避免并发充值互相覆盖
        getOrCreateWallet(targetUserId);

        Wallet wallet = walletMapper.selectByUserIdForUpdate(targetUserId);

        if (wallet == null) {
            throw new IllegalArgumentException("目标用户钱包不存在");
        }

        long duplicated = walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getBusinessNo, businessNo)
        );

        if (duplicated > 0) {
            throw new IllegalArgumentException("重复的充值请求，请勿重复提交");
        }

        WalletRecord record = new WalletRecord();
        record.setUserId(targetUserId);
        record.setOrderId(null);
        record.setAmount(amount);
        record.setRecordType(RECORD_TYPE_ADMIN_RECHARGE);
        record.setBusinessNo(businessNo);
        record.setDescription(
                "管理员充值：管理员ID " + admin.getId()
                        + "，管理员用户名 " + admin.getUsername()
        );
        record.setCreatedAt(LocalDateTime.now());

        try {
            // 先写流水：business_no 唯一约束是并发重复请求的最终防线
            walletRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("重复的充值请求，请勿重复提交");
        }

        int updated = walletMapper.addBalance(
                wallet.getId(),
                targetUserId,
                amount
        );

        if (updated != 1) {
            throw new IllegalArgumentException("充值失败，请稍后重试");
        }

        WalletResponse response = toResponse(wallet);
        response.setBalance(wallet.getBalance().add(amount));

        return response;
    }

    /**
     * 分页查询当前用户的钱包流水
     */
    public WalletRecordPageResponse getRecords(
            String token,
            Integer page,
            Integer size) {

        Long userId = getCurrentUserId(token);

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须大于0");
        }

        if (pageSize < 1 || pageSize > 50) {
            throw new IllegalArgumentException("每页数量必须在1到50之间");
        }

        long total = walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getUserId, userId)
        );

        long offset = (long) (pageNo - 1) * pageSize;

        List<WalletRecord> records = walletRecordMapper.selectList(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getUserId, userId)
                        .orderByDesc(WalletRecord::getCreatedAt)
                        .orderByDesc(WalletRecord::getId)
                        .last("LIMIT " + offset + ", " + pageSize)
        );

        List<WalletRecordResponse> list = new ArrayList<>();

        for (WalletRecord record : records) {

            WalletRecordResponse item = new WalletRecordResponse();
            item.setId(record.getId());
            item.setAmount(record.getAmount());
            item.setRecordType(record.getRecordType());
            item.setBusinessNo(record.getBusinessNo());
            item.setDescription(record.getDescription());
            item.setOrderId(record.getOrderId());
            item.setCreatedAt(record.getCreatedAt());

            list.add(item);
        }

        WalletRecordPageResponse response = new WalletRecordPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(pageNo);
        response.setSize(pageSize);
        response.setTotalPages((total + pageSize - 1) / pageSize);

        return response;
    }

    /**
     * 获取或初始化钱包
     * 依赖 wallet.user_id 唯一约束处理并发初始化
     */
    @Transactional(rollbackFor = Exception.class)
    public Wallet getOrCreateWallet(Long userId) {

        Wallet wallet = walletMapper.selectByUserId(userId);

        if (wallet != null) {
            return wallet;
        }

        Wallet created = new Wallet();
        created.setUserId(userId);
        created.setBalance(BigDecimal.ZERO);

        try {
            walletMapper.insert(created);

            // 重新读取以获取数据库生成的更新时间
            Wallet saved = walletMapper.selectByUserId(userId);

            return saved == null ? created : saved;
        } catch (DuplicateKeyException e) {
            // 并发初始化时由唯一约束兜底，重新读取已存在的钱包
            Wallet concurrent = walletMapper.selectByUserId(userId);

            if (concurrent == null) {
                throw new IllegalArgumentException("钱包初始化失败，请重试");
            }

            return concurrent;
        }
    }

    /**
     * 锁定钱包行并返回，用于订单支付
     */
    @Transactional(rollbackFor = Exception.class)
    public Wallet lockWallet(Long userId) {

        getOrCreateWallet(userId);

        Wallet wallet = walletMapper.selectByUserIdForUpdate(userId);

        if (wallet == null) {
            throw new IllegalArgumentException("钱包不存在");
        }

        return wallet;
    }

    /**
     * 条件扣减余额，余额不足时抛出业务异常
     */
    public void deductBalance(Long walletId, Long userId, BigDecimal amount) {

        int updated = walletMapper.deductBalance(walletId, userId, amount);

        if (updated != 1) {
            throw new IllegalArgumentException("钱包余额不足，请先充值");
        }
    }

    /**
     * 校验充值金额：大于 0、最多两位小数、不超过单次上限
     */
    private void validateRechargeAmount(BigDecimal amount) {

        if (amount == null) {
            throw new IllegalArgumentException("充值金额不能为空");
        }

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("充值金额必须大于0");
        }

        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("充值金额最多保留两位小数");
        }

        if (amount.compareTo(MAX_RECHARGE_AMOUNT) > 0) {
            throw new IllegalArgumentException("单次充值金额不能超过10000元");
        }
    }

    private WalletResponse toResponse(Wallet wallet) {

        WalletResponse response = new WalletResponse();
        response.setWalletId(wallet.getId());
        response.setBalance(wallet.getBalance());
        response.setUpdatedAt(wallet.getUpdatedAt());

        return response;
    }

    /**
     * 从已校验的 JWT 中获取当前登录用户
     */
    private Long getCurrentUserId(String token) {

        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("请先登录");
        }

        Long userId;

        try {
            userId = jwtUtil.getUserId(token);
        } catch (Exception e) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new UnauthorizedException("用户不存在");
        }

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new UnauthorizedException("账号状态异常，无法操作钱包");
        }

        return user.getId();
    }
}
