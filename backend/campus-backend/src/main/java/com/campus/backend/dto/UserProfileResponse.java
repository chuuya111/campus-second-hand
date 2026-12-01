package com.campus.backend.dto;

import com.campus.backend.entity.User;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 安全的用户资料响应，不包含密码等敏感字段。
 */
@Data
@AllArgsConstructor
public class UserProfileResponse {

    private Long id;

    private String username;

    private String realName;

    private String phone;

    private String email;

    private String avatar;

    private String city;

    private String gender;

    private String bankAccount;

    private String role;

    private String status;

    private LocalDateTime createdAt;

    public static UserProfileResponse from(User user) {

        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                user.getPhone(),
                user.getEmail(),
                user.getAvatar(),
                user.getCity(),
                user.getGender(),
                user.getBankAccount(),
                user.getRole(),
                user.getStatus(),
                user.getCreatedAt()
        );
    }
}
