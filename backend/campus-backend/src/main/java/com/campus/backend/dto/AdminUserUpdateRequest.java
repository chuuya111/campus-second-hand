package com.campus.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理员修改用户资料请求。
 * 仅允许修改资料字段和审核状态，不允许修改用户名、密码、角色。
 */
@Data
public class AdminUserUpdateRequest {

    @Size(max = 50, message = "真实姓名不能超过50位")
    private String realName;

    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱不能超过100位")
    private String email;

    @Size(max = 50, message = "城市不能超过50位")
    private String city;

    @Pattern(regexp = "^(男|女|保密)?$", message = "性别只能为男、女或保密")
    private String gender;

    @Pattern(regexp = "^(\\d{16})?$", message = "银行账号必须为16位数字")
    private String bankAccount;

    @Pattern(
            regexp = "^(PENDING|ACTIVE|REJECTED)$",
            message = "用户状态只能为 PENDING、ACTIVE 或 REJECTED"
    )
    private String status;
}
