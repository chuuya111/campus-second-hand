package com.campus.backend;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.support.TestDatabaseGuardConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 注册验证码保护测试。
 *
 * <p>使用 test Profile + 数据库守卫，只会连接 campus_second_hand_test。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseGuardConfig.class)
class RegisterCaptchaGuardTest {

    private static final String USERNAME = "S3B1_captcha_user";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserMapper userMapper;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();

        cleanUser();
    }

    @AfterEach
    void tearDown() {
        cleanUser();
    }

    @Test
    void shouldRejectRegisterWithoutCaptcha() throws Exception {

        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + USERNAME + "\","
                                + "\"password\":\"Test123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        assertEquals(0L, countUser(),
                "验证码缺失时不应创建用户");
    }

    @Test
    void shouldRejectRegisterWithUnknownCaptchaId() throws Exception {

        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"captchaId\":\"not-exists\","
                                + "\"captchaCode\":\"ABCD\","
                                + "\"username\":\"" + USERNAME + "\","
                                + "\"password\":\"Test123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("验证码已失效，请刷新后重试"));

        assertEquals(0L, countUser(),
                "验证码无效时不应创建用户");
    }

    @Test
    void shouldExposeCaptchaImageFromBackend() throws Exception {

        mockMvc.perform(get("/captcha"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.captchaId").isNotEmpty())
                .andExpect(jsonPath("$.data.imageBase64")
                        .value(org.hamcrest.Matchers
                                .startsWith("data:image/png;base64,")));
    }

    private long countUser() {

        return userMapper.selectCount(
                new QueryWrapper<User>().eq("username", USERNAME));
    }

    private void cleanUser() {

        userMapper.delete(
                new QueryWrapper<User>().eq("username", USERNAME));
    }
}
