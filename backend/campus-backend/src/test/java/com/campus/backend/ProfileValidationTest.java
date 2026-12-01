package com.campus.backend;

import com.campus.backend.dto.AdminUserUpdateRequest;
import com.campus.backend.dto.MerchantApplyRequest;
import com.campus.backend.dto.RegisterRequest;
import com.campus.backend.dto.UpdateProfileRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 资料字段校验规则单元测试：不连接数据库。
 */
class ProfileValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {

        validator = Validation.buildDefaultValidatorFactory()
                .getValidator();
    }

    @Test
    void shouldAcceptValidRegisterRequest() {

        assertTrue(messages(validRegister()).isEmpty());
    }

    @Test
    void shouldRejectNon16DigitBankAccount() {

        RegisterRequest request = validRegister();
        request.setBankAccount("123456789012345");

        assertTrue(messages(request).contains("银行账号必须为16位数字"));
    }

    @Test
    void shouldRejectInvalidGender() {

        RegisterRequest request = validRegister();
        request.setGender("未知");

        assertTrue(messages(request).contains("性别只能为男、女或保密"));
    }

    @Test
    void shouldRejectUpdateProfileWithInvalidBankAccount() {

        UpdateProfileRequest request = new UpdateProfileRequest();
        request.setBankAccount("1234abcd56789012");

        assertTrue(messages(request).contains("银行账号必须为16位数字"));
    }

    @Test
    void shouldAcceptEmptyOptionalProfileFields() {

        UpdateProfileRequest request = new UpdateProfileRequest();
        request.setBankAccount("");
        request.setGender("");
        request.setCity("");

        assertTrue(messages(request).isEmpty());
    }

    @Test
    void shouldRequireMerchantRequiredFields() {

        MerchantApplyRequest request = new MerchantApplyRequest();

        Set<String> messages = messages(request);

        assertTrue(messages.contains("申请人姓名不能为空"));
        assertTrue(messages.contains("性别不能为空"));
        assertTrue(messages.contains("银行账号不能为空"));
        assertTrue(messages.contains("请上传身份证图片"));
        assertTrue(messages.contains("请上传营业执照图片"));
    }

    @Test
    void shouldValidateMerchantPhoneBankAccountAndGender() {

        MerchantApplyRequest request = validMerchant();
        request.setPhone("123456");
        request.setBankAccount("1234567890123456x");
        request.setGender("保密");

        Set<String> messages = messages(request);

        assertTrue(messages.contains("手机号格式不正确"));
        assertTrue(messages.contains("银行账号必须为16位数字"));
        assertTrue(messages.contains("性别只能为男或女"));
    }

    @Test
    void shouldRejectInvalidAdminStatus() {

        AdminUserUpdateRequest request = new AdminUserUpdateRequest();
        request.setStatus("LOCKED");

        assertTrue(messages(request).contains(
                "用户状态只能为 PENDING、ACTIVE 或 REJECTED"));

        assertFalse(messages(request).isEmpty());
    }

    // ==================== 测试数据 ====================

    private RegisterRequest validRegister() {

        RegisterRequest request = new RegisterRequest();
        request.setCaptchaId("captcha-id");
        request.setCaptchaCode("ABCD");
        request.setUsername("s3b1_user");
        request.setPassword("Test123456");
        request.setBankAccount("1234567890123456");
        request.setGender("男");
        request.setCity("北京");

        return request;
    }

    private MerchantApplyRequest validMerchant() {

        MerchantApplyRequest request = new MerchantApplyRequest();
        request.setShopName("测试店铺");
        request.setRealName("张三");
        request.setGender("男");
        request.setPhone("13800000001");
        request.setBankAccount("1234567890123456");
        request.setIdCardImage("/uploads/id.png");
        request.setBusinessLicenseImage("/uploads/license.png");

        return request;
    }

    private Set<String> messages(Object target) {

        return validator.validate(target)
                .stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.toSet());
    }
}
