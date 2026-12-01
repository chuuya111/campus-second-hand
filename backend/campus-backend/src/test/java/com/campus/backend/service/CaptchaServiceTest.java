package com.campus.backend.service;

import com.campus.backend.dto.CaptchaResponse;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图片验证码单元测试：不连接数据库。
 */
class CaptchaServiceTest {

    private final CaptchaService captchaService = new CaptchaService();

    @Test
    void shouldGeneratePngImageAndId() {

        CaptchaResponse response = captchaService.generate();

        assertTrue(response.getCaptchaId() != null
                && !response.getCaptchaId().isBlank());

        String prefix = "data:image/png;base64,";

        assertTrue(response.getImageBase64().startsWith(prefix));

        byte[] image = Base64.getDecoder().decode(
                response.getImageBase64().substring(prefix.length()));

        // PNG 文件头
        assertArrayEquals(
                new byte[]{(byte) 0x89, 'P', 'N', 'G'},
                new byte[]{
                        image[0], image[1], image[2], image[3]
                }
        );
    }

    @Test
    void shouldAcceptCorrectCodeIgnoringCase() throws Exception {

        CaptchaResponse response = captchaService.generate();

        String code = codeOf(response.getCaptchaId());

        // 小写输入也应当通过
        captchaService.validate(
                response.getCaptchaId(),
                code.toLowerCase()
        );
    }

    @Test
    void shouldRejectReusedCaptcha() throws Exception {

        CaptchaResponse response = captchaService.generate();

        String code = codeOf(response.getCaptchaId());

        captchaService.validate(response.getCaptchaId(), code);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> captchaService.validate(
                        response.getCaptchaId(), code)
        );

        assertEquals("验证码已失效，请刷新后重试", exception.getMessage());
    }

    @Test
    void shouldRejectWrongCodeAndInvalidateAfterThreeFailures()
            throws Exception {

        CaptchaResponse response = captchaService.generate();

        String correct = codeOf(response.getCaptchaId());

        String wrong = correct.equals("AAAA") ? "BBBB" : "AAAA";

        for (int i = 0; i < 3; i++) {
            IllegalArgumentException exception = assertThrows(
                    IllegalArgumentException.class,
                    () -> captchaService.validate(
                            response.getCaptchaId(), wrong)
            );
            assertEquals("图片验证码错误", exception.getMessage());
        }

        // 连续失败达到上限后验证码作废，即使输入正确也不能再用
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> captchaService.validate(
                        response.getCaptchaId(), correct)
        );

        assertEquals("验证码已失效，请刷新后重试", exception.getMessage());
    }

    @Test
    void shouldRejectExpiredCaptcha() throws Exception {

        CaptchaService shortLived = new CaptchaService(1L);

        CaptchaResponse response = shortLived.generate();

        String code = codeOf(shortLived, response.getCaptchaId());

        Thread.sleep(20);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> shortLived.validate(response.getCaptchaId(), code)
        );

        assertEquals("验证码已过期，请刷新后重试", exception.getMessage());
    }

    @Test
    void shouldRejectUnknownIdAndBlankCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> captchaService.validate("not-exists", "ABCD")
        );

        CaptchaResponse response = captchaService.generate();

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> captchaService.validate(
                        response.getCaptchaId(), "   ")
        );

        assertEquals("请输入图片验证码", exception.getMessage());
    }

    // ==================== 测试辅助：读取服务端生成的验证码 ====================

    private String codeOf(String captchaId) throws Exception {
        return codeOf(captchaService, captchaId);
    }

    @SuppressWarnings("unchecked")
    private String codeOf(CaptchaService service, String captchaId)
            throws Exception {

        Field storeField = CaptchaService.class
                .getDeclaredField("store");

        storeField.setAccessible(true);

        Map<String, Object> store =
                (Map<String, Object>) storeField.get(service);

        Object entry = store.get(captchaId);

        Field codeField = entry.getClass().getDeclaredField("code");
        codeField.setAccessible(true);

        return (String) codeField.get(entry);
    }
}
