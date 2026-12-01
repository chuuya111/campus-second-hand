package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.PointsAccountResponse;
import com.campus.backend.dto.PointsRecordPageResponse;
import com.campus.backend.dto.PointsRecordResponse;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.PointsRecord;
import com.campus.backend.entity.User;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.mapper.PointsAccountMapper;
import com.campus.backend.mapper.PointsRecordMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 积分账户基础服务。
 *
 * <p>本批次只提供账户、余额与流水的基础能力，不接入支付、退款、确认收货。</p>
 *
 * <p>所有余额变更与流水写入在同一事务内完成；业务唯一号保证重复请求幂等；
 * 积分余额允许为负。</p>
 */
@Service
public class PointsAccountService {

    private static final int DEFAULT_PAGE_SIZE = 10;

    private static final int MAX_PAGE_SIZE = 50;

    private static final int MAX_BUSINESS_NO_LENGTH = 64;

    private final PointsAccountMapper pointsAccountMapper;

    private final PointsRecordMapper pointsRecordMapper;

    private final UserMapper userMapper;

    private final JwtUtil jwtUtil;

    public PointsAccountService(
            PointsAccountMapper pointsAccountMapper,
            PointsRecordMapper pointsRecordMapper,
            UserMapper userMapper,
            JwtUtil jwtUtil) {

        this.pointsAccountMapper = pointsAccountMapper;
        this.pointsRecordMapper = pointsRecordMapper;
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 查询当前登录用户积分账户，首次访问自动初始化
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccountResponse getAccount(String token) {

        Long userId = getCurrentUserId(token);

        PointsAccount account = getOrCreateAccount(userId);

        return toResponse(account);
    }

    /**
     * 按用户查询积分账户；不存在时初始化
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccount getOrCreateAccount(Long userId) {

        if (userId == null) {
            throw new IllegalArgumentException("用户ID不能为空");
        }

        PointsAccount account = pointsAccountMapper.selectByUserId(userId);

        if (account != null) {
            return account;
        }

        PointsAccount created = new PointsAccount();
        created.setUserId(userId);
        created.setBalance(0);

        try {
            pointsAccountMapper.insert(created);

            PointsAccount saved = pointsAccountMapper.selectByUserId(userId);

            return saved == null ? created : saved;

        } catch (DuplicateKeyException e) {

            // 并发首次创建由 uk_points_account_user 兜底
            PointsAccount concurrent = pointsAccountMapper.selectByUserId(userId);

            if (concurrent == null) {
                throw new BusinessException("积分账户初始化失败，请重试");
            }

            return concurrent;
        }
    }

    /**
     * 锁定积分账户行；不存在时先初始化
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccount lockAccount(Long userId) {

        getOrCreateAccount(userId);

        PointsAccount account = pointsAccountMapper.selectByUserIdForUpdate(userId);

        if (account == null) {
            throw new BusinessException("积分账户不存在");
        }

        return account;
    }

    /**
     * 增加积分并写流水
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccount addPoints(
            Long userId,
            int points,
            String recordType,
            String businessNo,
            String description,
            Long orderId,
            Long orderItemId,
            String grantSource) {

        if (points <= 0) {
            throw new IllegalArgumentException("增加积分必须大于0");
        }

        return changePoints(
                userId,
                points,
                recordType,
                businessNo,
                description,
                orderId,
                orderItemId,
                grantSource
        );
    }

    /**
     * 扣减积分并写流水；允许扣成负数
     */
    @Transactional(rollbackFor = Exception.class)
    public PointsAccount deductPoints(
            Long userId,
            int points,
            String recordType,
            String businessNo,
            String description,
            Long orderId,
            Long orderItemId,
            String grantSource) {

        if (points <= 0) {
            throw new IllegalArgumentException("扣减积分必须大于0");
        }

        return changePoints(
                userId,
                -points,
                recordType,
                businessNo,
                description,
                orderId,
                orderItemId,
                grantSource
        );
    }

    /**
     * 查询当前用户积分流水分页
     */
    public PointsRecordPageResponse getRecords(
            String token,
            Integer page,
            Integer size) {

        Long userId = getCurrentUserId(token);

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : size;

        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须大于0");
        }

        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页数量必须在1到50之间");
        }

        long total = pointsRecordMapper.selectCount(
                new LambdaQueryWrapper<PointsRecord>()
                        .eq(PointsRecord::getUserId, userId)
        );

        long offset = (long) (pageNo - 1) * pageSize;

        List<PointsRecord> records = pointsRecordMapper.selectList(
                new LambdaQueryWrapper<PointsRecord>()
                        .eq(PointsRecord::getUserId, userId)
                        .orderByDesc(PointsRecord::getCreatedAt)
                        .orderByDesc(PointsRecord::getId)
                        .last("LIMIT " + offset + ", " + pageSize)
        );

        List<PointsRecordResponse> list = new ArrayList<>();

        for (PointsRecord record : records) {
            list.add(toRecordResponse(record));
        }

        PointsRecordPageResponse response = new PointsRecordPageResponse();
        response.setList(list);
        response.setTotal(total);
        response.setPage(pageNo);
        response.setSize(pageSize);
        response.setTotalPages((total + pageSize - 1) / pageSize);

        return response;
    }

    /**
     * 从 JWT 中解析当前登录用户ID；供控制器做跨用户访问校验
     */
    public Long getCurrentUserId(String token) {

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

        return userId;
    }

    /**
     * 余额变更 + 流水写入，同一事务
     */
    private PointsAccount changePoints(
            Long userId,
            int delta,
            String recordType,
            String businessNo,
            String description,
            Long orderId,
            Long orderItemId,
            String grantSource) {

        if (userId == null) {
            throw new IllegalArgumentException("用户ID不能为空");
        }

        if (delta == 0) {
            throw new IllegalArgumentException("积分变动值不能为0");
        }

        if (recordType == null || recordType.isBlank()) {
            throw new IllegalArgumentException("积分流水类型不能为空");
        }

        if (businessNo == null || businessNo.isBlank()) {
            throw new IllegalArgumentException("积分业务唯一号不能为空");
        }

        if (businessNo.length() > MAX_BUSINESS_NO_LENGTH) {
            throw new IllegalArgumentException("积分业务唯一号不能超过64位");
        }

        PointsAccount account = lockAccount(userId);

        // 加锁后再次检查，保证顺序重复请求直接返回，不重复变更余额
        PointsRecord existing = pointsRecordMapper.selectByBusinessNoForUpdate(businessNo);

        if (existing != null) {
            if (!userId.equals(existing.getUserId())) {
                throw new BusinessException("积分业务唯一号已被占用");
            }

            return account;
        }

        int before = account.getBalance() == null ? 0 : account.getBalance();
        int after = before + delta;

        PointsRecord record = new PointsRecord();
        record.setUserId(userId);
        record.setPoints(delta);
        record.setRecordType(recordType);
        record.setDescription(description);
        record.setBusinessNo(businessNo);
        record.setOrderId(orderId);
        record.setOrderItemId(orderItemId);
        record.setBalanceBefore(before);
        record.setBalanceAfter(after);
        record.setGrantSource(grantSource);
        record.setCreatedAt(LocalDateTime.now());

        try {
            pointsRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 并发同业务号：唯一键插入失败，余额尚未变更，必须复核已落库流水归属
            PointsRecord concurrent = pointsRecordMapper.selectByBusinessNoForUpdate(businessNo);

            if (concurrent == null) {
                throw new BusinessException("积分业务唯一号冲突，请重试");
            }

            if (!userId.equals(concurrent.getUserId())) {
                throw new BusinessException("积分业务唯一号已被占用");
            }

            // 同一用户重复请求：已有流水即为本次结果，直接返回当前账户，不再变更余额
            PointsAccount current = pointsAccountMapper.selectByUserIdForUpdate(userId);

            return current == null ? account : current;
        }

        int updated = delta > 0
                ? pointsAccountMapper.addBalance(userId, delta)
                : pointsAccountMapper.deductBalance(userId, -delta);

        if (updated != 1) {
            throw new BusinessException("积分余额更新失败");
        }

        account.setBalance(after);

        return account;
    }

    private PointsAccountResponse toResponse(PointsAccount account) {

        int balance = account.getBalance() == null ? 0 : account.getBalance();

        PointsAccountResponse response = new PointsAccountResponse();
        response.setUserId(account.getUserId());
        response.setBalance(balance);
        response.setAvailablePoints(Math.max(balance, 0));
        response.setNegative(balance < 0);
        response.setUpdatedAt(account.getUpdatedAt());

        return response;
    }

    private PointsRecordResponse toRecordResponse(PointsRecord record) {

        PointsRecordResponse response = new PointsRecordResponse();
        response.setId(record.getId());
        response.setPoints(record.getPoints());
        response.setRecordType(record.getRecordType());
        response.setDescription(record.getDescription());
        response.setBusinessNo(record.getBusinessNo());
        response.setOrderId(record.getOrderId());
        response.setOrderItemId(record.getOrderItemId());
        response.setBalanceBefore(record.getBalanceBefore());
        response.setBalanceAfter(record.getBalanceAfter());
        response.setGrantSource(record.getGrantSource());
        response.setCreatedAt(record.getCreatedAt());

        return response;
    }
}
