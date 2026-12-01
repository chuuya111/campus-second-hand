package com.campus.backend;

import com.campus.backend.exception.BusinessException;
import com.campus.backend.exception.ForbiddenException;
import com.campus.backend.exception.GlobalExceptionHandler;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.exception.UnauthorizedException;
import io.jsonwebtoken.JwtException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全局异常处理测试
 * 使用 standalone MockMvc，不依赖数据库与 Spring 容器
 */
class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldReturn400WhenRequestParamInvalid() throws Exception {

        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("用户名不能为空"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn400WhenBodyMissing() throws Exception {

        mockMvc.perform(post("/test/validate")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn400WhenBusinessException() throws Exception {

        mockMvc.perform(post("/test/business"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("库存不足"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn400WhenIllegalArgument() throws Exception {

        mockMvc.perform(get("/test/illegal-argument"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("金额必须大于0"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn401WhenAuthorizationHeaderMissing() throws Exception {

        mockMvc.perform(get("/test/auth-header"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("请提供有效的登录凭证"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn401WhenTokenInvalid() throws Exception {

        mockMvc.perform(get("/test/jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("登录凭证无效或已过期"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn401WhenUnauthorizedException() throws Exception {

        mockMvc.perform(get("/test/unauthorized"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("请先登录"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn403WhenForbidden() throws Exception {

        mockMvc.perform(get("/test/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("无权操作商品分类"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn404WhenResourceNotFound() throws Exception {

        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("订单不存在"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void shouldReturn500WithoutLeakingInternalInfo() throws Exception {

        MvcResult result = mockMvc.perform(get("/test/unknown"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message")
                        .value("系统繁忙，请稍后重试"))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertFalse(body.contains("root"), "响应不应泄露数据库账号");
        assertFalse(body.contains("123456"), "响应不应泄露数据库密码");
        assertFalse(body.contains("java.sql"), "响应不应泄露 SQL 异常信息");
        assertFalse(body.contains("IllegalStateException"),
                "响应不应泄露异常类型");
    }

    // ==================== 测试用 Controller ====================

    @RestController
    public static class TestController {

        @PostMapping("/test/validate")
        public Map<String, Object> validate(
                @Valid @RequestBody Payload payload) {

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("message", "ok");
            result.put("data", payload.getUsername());

            return result;
        }

        @PostMapping("/test/business")
        public String business() {
            throw new BusinessException("库存不足");
        }

        @GetMapping("/test/illegal-argument")
        public String illegalArgument() {
            throw new IllegalArgumentException("金额必须大于0");
        }

        @GetMapping("/test/auth-header")
        public String authHeader(
                @RequestHeader("Authorization") String authorization) {
            return authorization;
        }

        @GetMapping("/test/jwt")
        public String jwt() {
            throw new JwtException("JWT expired");
        }

        @GetMapping("/test/unauthorized")
        public String unauthorized() {
            throw new UnauthorizedException("请先登录");
        }

        @GetMapping("/test/forbidden")
        public String forbidden() {
            throw new ForbiddenException("无权操作商品分类");
        }

        @GetMapping("/test/not-found")
        public String notFound() {
            throw new NotFoundException("订单不存在");
        }

        @GetMapping("/test/unknown")
        public String unknown() {
            throw new IllegalStateException(
                    "java.sql.SQLException: 数据库连接失败 root/123456");
        }
    }

    public static class Payload {

        @NotBlank(message = "用户名不能为空")
        private String username;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }
    }
}
