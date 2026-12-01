package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.AdminUserUpdateRequest;
import com.campus.backend.dto.UserProfileResponse;
import com.campus.backend.entity.User;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.UserReferenceMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class AdminService {

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final UserService userService;
    private final UserReferenceMapper userReferenceMapper;

    public AdminService(
            UserMapper userMapper,
            JwtUtil jwtUtil,
            UserService userService,
            UserReferenceMapper userReferenceMapper) {

        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
        this.userService = userService;
        this.userReferenceMapper = userReferenceMapper;
    }

    // 验证当前请求是否来自已审核通过的管理员
    public User checkAdmin(String token) {

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("请先登录");
        }

        try {
            Long userId = jwtUtil.getUserId(token);
            User admin = userMapper.selectById(userId);

            if (admin == null
                    || !"ADMIN".equals(admin.getRole())
                    || !"ACTIVE".equals(admin.getStatus())) {
                throw new IllegalArgumentException("没有管理员权限");
            }

            return admin;

        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("登录凭证无效或已过期");
        }
    }

    // 查询待审核用户
    public List<User> getPendingUsers() {

        return userMapper.selectList(
                new QueryWrapper<User>()
                        .eq("status", "PENDING")
                        .eq("role", "USER")
                        .orderByAsc("id")
        );
    }

    // 审核用户
    @Transactional
    public void auditUser(Long userId, String status) {

        if (!"ACTIVE".equals(status) && !"REJECTED".equals(status)) {
            throw new IllegalArgumentException("审核状态不正确");
        }

        User user = userMapper.selectById(userId);

        if (user == null || !"USER".equals(user.getRole())) {
            throw new IllegalArgumentException("用户不存在");
        }

        if (!"PENDING".equals(user.getStatus())) {
            throw new IllegalArgumentException("该用户已经审核过");
        }

        user.setStatus(status);
        userMapper.updateById(user);
    }

    // ==================== 管理员用户管理 ====================

    // 查询全部用户
    public List<UserProfileResponse> listUsers(String authorization) {

        requireAdmin(authorization);

        return userMapper.selectList(
                        new QueryWrapper<User>().orderByAsc("id"))
                .stream()
                .map(UserProfileResponse::from)
                .toList();
    }

    // 管理员修改用户资料（白名单字段）
    @Transactional
    public UserProfileResponse updateUser(
            String authorization,
            Long userId,
            AdminUserUpdateRequest request) {

        requireAdmin(authorization);

        User target = userMapper.selectById(userId);

        if (target == null) {
            throw new NotFoundException("用户不存在");
        }

        if ("ADMIN".equals(target.getRole())) {
            throw new ForbiddenException("不能修改管理员账号");
        }

        LambdaUpdateWrapper<User> update = new LambdaUpdateWrapper<>();
        update.eq(User::getId, userId);

        boolean changed = false;

        if (request.getRealName() != null) {
            update.set(User::getRealName, normalize(request.getRealName()));
            changed = true;
        }

        if (request.getPhone() != null) {
            update.set(User::getPhone, normalize(request.getPhone()));
            changed = true;
        }

        if (request.getEmail() != null) {
            update.set(User::getEmail, normalize(request.getEmail()));
            changed = true;
        }

        if (request.getCity() != null) {
            update.set(User::getCity, normalize(request.getCity()));
            changed = true;
        }

        if (request.getGender() != null) {
            update.set(User::getGender, normalize(request.getGender()));
            changed = true;
        }

        if (request.getBankAccount() != null) {
            update.set(
                    User::getBankAccount,
                    normalize(request.getBankAccount())
            );
            changed = true;
        }

        if (request.getStatus() != null) {
            update.set(User::getStatus, request.getStatus());
            changed = true;
        }

        if (changed) {
            userMapper.update(null, update);
        }

        return UserProfileResponse.from(userMapper.selectById(userId));
    }

    /**
     * 管理员删除用户。
     *
     * <p>只要存在订单、商家、资金流水、退货、评价、积分或审核记录，
     * 就拒绝删除，避免破坏历史数据。</p>
     */
    @Transactional
    public void deleteUser(String authorization, Long userId) {

        User admin = requireAdmin(authorization);

        User target = userMapper.selectById(userId);

        if (target == null) {
            throw new NotFoundException("用户不存在");
        }

        if ("ADMIN".equals(target.getRole())) {
            throw new ForbiddenException("不能删除管理员账号");
        }

        if (admin.getId().equals(userId)) {
            throw new ForbiddenException("不能删除当前登录账号");
        }

        if (userReferenceMapper.countOrders(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在订单记录，不能删除");
        }

        if (userReferenceMapper.countMerchants(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在商家记录，不能删除");
        }

        if (userReferenceMapper.countWalletRecords(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在钱包流水，不能删除");
        }

        BigDecimal balance =
                userReferenceMapper.selectWalletBalance(userId);

        if (balance != null && balance.signum() != 0) {
            throw new IllegalArgumentException(
                    "该用户钱包余额不为0，不能删除");
        }

        if (userReferenceMapper.countReturnRequests(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在退货记录，不能删除");
        }

        if (userReferenceMapper.countReviews(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在评价记录，不能删除");
        }

        if (userReferenceMapper.countPointsRecords(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在积分记录，不能删除");
        }

        if (userReferenceMapper.countUserAudits(userId) > 0) {
            throw new IllegalArgumentException(
                    "该用户存在审核记录，不能删除");
        }

        // 余额为0且无流水的钱包属于可清理的附属数据
        userReferenceMapper.deleteEmptyWallet(userId);

        userMapper.deleteById(userId);
    }

    public User requireAdmin(String authorization) {

        User current = userService.getCurrentUser(authorization);

        if (!"ADMIN".equals(current.getRole())) {
            throw new ForbiddenException("没有管理员权限");
        }

        return current;
    }

    private static String normalize(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();

        return trimmed.isEmpty() ? null : trimmed;
    }
}