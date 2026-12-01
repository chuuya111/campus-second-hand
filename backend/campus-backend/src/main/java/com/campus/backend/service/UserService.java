package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.RegisterRequest;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.UserMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.backend.dto.ChangePasswordRequest;
import com.campus.backend.dto.LoginRequest;
import com.campus.backend.dto.LoginResponse;
import com.campus.backend.dto.UpdateProfileRequest;
import com.campus.backend.dto.UserProfileResponse;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.exception.UnauthorizedException;
import com.campus.backend.utils.JwtUtil;
import io.jsonwebtoken.JwtException;

import java.util.List;

@Service
public class UserService {

    private final JwtUtil jwtUtil;
    private final UserMapper userMapper;
    private final CaptchaService captchaService;

    private final BCryptPasswordEncoder passwordEncoder =
            new BCryptPasswordEncoder();

    public UserService(
            UserMapper userMapper,
            JwtUtil jwtUtil,
            CaptchaService captchaService) {
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
        this.captchaService = captchaService;
    }

    @Transactional
    public void register(RegisterRequest request) {

        // 1. 先由后端校验图片验证码，验证码不存在/过期/错误都不会继续
        captchaService.validate(
                request.getCaptchaId(),
                request.getCaptchaCode()
        );

        // 2. 检查用户名是否已经存在
        Long count = userMapper.selectCount(
                new QueryWrapper<User>()
                        .eq("username", request.getUsername())
        );

        if (count > 0) {
            throw new IllegalArgumentException("用户名已经被注册");
        }

        // 3. 创建用户对象
        User user = new User();

        user.setUsername(request.getUsername());

        // 4. 密码加密，绝不保存明文密码
        user.setPassword(
                passwordEncoder.encode(request.getPassword())
        );

        user.setRealName(normalize(request.getRealName()));
        user.setPhone(normalize(request.getPhone()));
        user.setEmail(normalize(request.getEmail()));
        user.setCity(normalize(request.getCity()));
        user.setGender(normalize(request.getGender()));
        user.setBankAccount(normalize(request.getBankAccount()));

        // 5. 设置普通用户角色和待审核状态
        user.setRole("USER");
        user.setStatus("PENDING");

        // 6. 保存到数据库
        userMapper.insert(user);
    }
    // 用户登录
public LoginResponse login(LoginRequest request) {

    // 1. 根据用户名查询用户
    User user = userMapper.selectOne(
            new QueryWrapper<User>()
                    .eq("username", request.getUsername())
    );

    if (user == null) {
        throw new IllegalArgumentException("用户名或密码错误");
    }

    // 2. 验证密码
    if (!passwordEncoder.matches(
            request.getPassword(),
            user.getPassword())) {
        throw new IllegalArgumentException("用户名或密码错误");
    }

    // 3. 检查审核状态
    if (!"ACTIVE".equals(user.getStatus())) {
        throw new IllegalArgumentException("账号尚未审核通过，暂时无法登录");
    }

    // 4. 生成 JWT
    String token = jwtUtil.generateToken(
            user.getId(),
            user.getUsername()
    );

    // 5. 返回安全的用户信息
    return new LoginResponse(
            token,
            user.getId(),
            user.getUsername(),
            user.getRealName(),
            user.getRole()
    );
    }

    // ==================== 当前登录用户 ====================

    /**
     * 从 Authorization 请求头解析当前登录用户。
     * 不接受任何前端传入的 userId。
     */
    public User getCurrentUser(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        String token = authorization.substring(7).trim();

        if (token.isEmpty()) {
            throw new UnauthorizedException("请提供有效的登录凭证");
        }

        Long userId;

        try {
            userId = jwtUtil.getUserId(token);
        } catch (JwtException e) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        if (userId == null) {
            throw new UnauthorizedException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new UnauthorizedException("登录用户不存在");
        }

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new UnauthorizedException("账号状态异常，请重新登录");
        }

        return user;
    }

    // 查询当前用户资料
    public UserProfileResponse getProfile(String authorization) {

        return UserProfileResponse.from(getCurrentUser(authorization));
    }

    // 修改当前用户资料（字段白名单）
    @Transactional
    public UserProfileResponse updateProfile(
            String authorization,
            UpdateProfileRequest request) {

        User user = getCurrentUser(authorization);

        LambdaUpdateWrapper<User> update = new LambdaUpdateWrapper<>();
        update.eq(User::getId, user.getId());

        boolean changed = false;

        if (request.getRealName() != null) {
            update.set(User::getRealName, request.getRealName().trim());
            changed = true;
        }

        if (request.getPhone() != null) {
            update.set(User::getPhone, request.getPhone().trim());
            changed = true;
        }

        if (request.getEmail() != null) {
            update.set(User::getEmail, request.getEmail().trim());
            changed = true;
        }

        if (request.getAvatar() != null) {
            update.set(User::getAvatar, request.getAvatar().trim());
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

        if (changed) {
            userMapper.update(null, update);
        }

        return UserProfileResponse.from(
                userMapper.selectById(user.getId()));
    }

    /**
     * 可选文本字段统一去空格，空串按 null 保存。
     */
    private static String normalize(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();

        return trimmed.isEmpty() ? null : trimmed;
    }

    // 修改当前用户密码
    @Transactional
    public void changePassword(
            String authorization,
            ChangePasswordRequest request) {

        User user = getCurrentUser(authorization);

        if (!passwordEncoder.matches(
                request.getOldPassword(),
                user.getPassword())) {
            throw new BusinessException("旧密码不正确");
        }

        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getPassword,
                        passwordEncoder.encode(request.getNewPassword())));
    }

    // ==================== 管理员用户查询 ====================

    // 管理员查询用户列表
    public List<UserProfileResponse> getAllUsers(String authorization) {

        User current = getCurrentUser(authorization);

        if (!"ADMIN".equals(current.getRole())) {
            throw new ForbiddenException("无权查看用户列表");
        }

        return userMapper.selectList(null)
                .stream()
                .map(UserProfileResponse::from)
                .toList();
    }

    // 按 ID 查询用户：本人或管理员
    public UserProfileResponse getUserById(
            String authorization,
            Long id) {

        User current = getCurrentUser(authorization);

        boolean admin = "ADMIN".equals(current.getRole());

        if (!admin && !current.getId().equals(id)) {
            throw new ForbiddenException("无权查看其他用户信息");
        }

        User target = userMapper.selectById(id);

        if (target == null) {
            throw new NotFoundException("用户不存在");
        }

        return UserProfileResponse.from(target);
    }
}