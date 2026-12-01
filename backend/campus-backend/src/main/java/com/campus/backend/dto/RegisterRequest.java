package com.campus.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RegisterRequest {

    @NotBlank(message = "验证码标识不能为空")
    private String captchaId;

    @NotBlank(message = "请输入图片验证码")
    private String captchaCode;

    @NotBlank(message = "用户名不能为空")
    @Size(min = 3, max = 50, message = "用户名长度必须为3到50位")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 72, message = "密码长度必须为6到72位")
    private String password;

    @Size(max = 50, message = "真实姓名不能超过50位")
    private String realName;

    @Size(max = 20, message = "手机号不能超过20位")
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
}