package com.campus.backend;

import com.campus.backend.config.WebCorsConfig;
import com.campus.backend.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CORS 配置测试
 * 使用独立 MVC 上下文，不依赖数据库
 */
class CorsConfigTest {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        AnnotationConfigWebApplicationContext context =
                new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(CorsTestConfig.class);
        context.refresh();

        mockMvc = MockMvcBuilders
                .webAppContextSetup(context)
                .build();
    }

    @Test
    void shouldAllowConfiguredOrigin() throws Exception {

        mockMvc.perform(get("/test/cors")
                        .header("Origin", ALLOWED_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(content().string("ok"));
    }

    @Test
    void shouldAllowConfiguredLoopbackIpOrigin() throws Exception {

        mockMvc.perform(get("/test/cors")
                        .header("Origin", "http://127.0.0.1:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin", "http://127.0.0.1:5173"));
    }

    @Test
    void shouldAllowOptionsPreflight() throws Exception {

        mockMvc.perform(options("/test/cors")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers",
                                "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(header().string(
                        "Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string(
                        "Access-Control-Allow-Headers",
                        allOf(
                                containsStringIgnoringCase("authorization"),
                                containsStringIgnoringCase("content-type"))))
                .andExpect(header().string(
                        "Access-Control-Max-Age", "3600"));
    }

    @Test
    void shouldRejectPreflightFromUnknownOrigin() throws Exception {

        mockMvc.perform(options("/test/cors")
                        .header("Origin", "http://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(
                        "Access-Control-Allow-Origin"));
    }

    @Test
    void shouldRejectActualRequestFromUnknownOrigin() throws Exception {

        mockMvc.perform(get("/test/cors")
                        .header("Origin", "http://evil.example.com"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(
                        "Access-Control-Allow-Origin"));
    }

    @Test
    void shouldKeepJwtRequirementAfterCors() throws Exception {

        mockMvc.perform(get("/test/secure")
                        .header("Origin", ALLOWED_ORIGIN))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shouldAccessSecuredApiWithTokenFromAllowedOrigin() throws Exception {

        mockMvc.perform(get("/test/secure")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Authorization", "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(content().string("ok"));
    }

    // ==================== 测试用配置与 Controller ====================

    @Configuration
    @EnableWebMvc
    @Import({WebCorsConfig.class, GlobalExceptionHandler.class})
    public static class CorsTestConfig {

        @Bean
        public TestController testController() {
            return new TestController();
        }
    }

    @RestController
    public static class TestController {

        @GetMapping("/test/cors")
        public String cors() {
            return "ok";
        }

        @GetMapping("/test/secure")
        public String secure(
                @RequestHeader("Authorization") String authorization) {
            return "ok";
        }
    }
}
