package com.campus.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 商家入驻申请。
 * 姓名、性别、手机号、银行账号为老师要求的必备资料，
 * 身份证与营业执照图片必须是先通过 /files/upload 上传得到的地址。
 */
@Data
public class MerchantApplyRequest {

    @NotBlank(message = "店铺名称不能为空")
    @Size(max = 100, message = "店铺名称不能超过100个字符")
    private String shopName;

    @Size(max = 2000, message = "店铺简介不能超过2000个字符")
    private String shopDescription;

    @NotBlank(message = "申请人姓名不能为空")
    @Size(max = 50, message = "申请人姓名不能超过50个字符")
    private String realName;

    @NotBlank(message = "性别不能为空")
    @Pattern(regexp = "^(男|女)$", message = "性别只能为男或女")
    private String gender;

    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    @NotBlank(message = "银行账号不能为空")
    @Pattern(regexp = "^\\d{16}$", message = "银行账号必须为16位数字")
    private String bankAccount;

    @NotBlank(message = "请上传身份证图片")
    @Size(max = 500, message = "身份证图片地址过长")
    private String idCardImage;

    @NotBlank(message = "请上传营业执照图片")
    @Size(max = 500, message = "营业执照图片地址过长")
    private String businessLicenseImage;
}
