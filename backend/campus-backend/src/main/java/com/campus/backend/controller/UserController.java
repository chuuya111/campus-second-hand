package com.campus.backend.controller;

import com.campus.backend.dto.ChangePasswordRequest;
import com.campus.backend.dto.LoginRequest;
import com.campus.backend.dto.LoginResponse;
import com.campus.backend.dto.RegisterRequest;
import com.campus.backend.dto.UpdateProfileRequest;
import com.campus.backend.dto.UserProfileResponse;
import com.campus.backend.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // 查询所有用户（仅管理员，返回安全 DTO）
    @GetMapping
    public List<UserProfileResponse> getAllUsers(
            @RequestHeader("Authorization") String authorization) {

        return userService.getAllUsers(authorization);
    }

    // 根据ID查询用户（本人或管理员，返回安全 DTO）
    @GetMapping("/{id}")
    public UserProfileResponse getUserById(
            @RequestHeader("Authorization") String authorization,
            @PathVariable Long id) {

        return userService.getUserById(authorization, id);
    }

    // 查询当前登录用户个人资料
    @GetMapping("/me")
    public Map<String, Object> getMyProfile(
            @RequestHeader("Authorization") String authorization) {

        return success("查询成功", userService.getProfile(authorization));
    }

    // 修改当前登录用户个人资料
    @PutMapping("/me")
    public Map<String, Object> updateMyProfile(
            @RequestHeader("Authorization") String authorization,
            @Valid @RequestBody UpdateProfileRequest request) {

        return success(
                "资料修改成功",
                userService.updateProfile(authorization, request)
        );
    }

    // 修改当前登录用户密码
    @PutMapping("/me/password")
    public Map<String, Object> changeMyPassword(
            @RequestHeader("Authorization") String authorization,
            @Valid @RequestBody ChangePasswordRequest request) {

        userService.changePassword(authorization, request);

        return success("密码修改成功", null);
    }

    // 用户注册
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(
            @Valid @RequestBody RegisterRequest request) {

        Map<String, Object> result = new HashMap<>();

        try {
            userService.register(request);

            result.put("success", true);
            result.put("message", "注册成功");
            return ResponseEntity.status(HttpStatus.CREATED).body(result);

        } catch (IllegalArgumentException e) {
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        }
    }
    // 用户登录
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request) {

    try {
        LoginResponse response = userService.login(request);
        return ResponseEntity.ok(response);

    } catch (IllegalArgumentException e) {
        Map<String, String> result = new HashMap<>();
        result.put("message", e.getMessage());
        return ResponseEntity.badRequest().body(result);
    }
    }

    private Map<String, Object> success(String message, Object data) {

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", message);

        if (data != null) {
            result.put("data", data);
        }

        return result;
    }
}
