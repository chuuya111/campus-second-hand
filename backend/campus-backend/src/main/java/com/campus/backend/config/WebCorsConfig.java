package com.campus.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS 跨域配置。
 *
 * 仅放开本地 Vue 开发服务器地址，不使用通配符。
 * JWT 通过 Authorization 请求头传递，不依赖 Cookie，
 * 因此 allowCredentials 保持 false。
 */
@Configuration
public class WebCorsConfig implements WebMvcConfigurer {

    /**
     * 允许的来源：
     * Vite 默认端口 5173，端口被占用时自动递增到 5174。
     * localhost 与 127.0.0.1 分别配置。
     */
    private static final String[] ALLOWED_ORIGINS = {
            "http://localhost:5173",
            "http://127.0.0.1:5173",
            "http://localhost:5174",
            "http://127.0.0.1:5174"
    };

    private static final String[] ALLOWED_METHODS = {
            "GET", "POST", "PUT", "DELETE", "OPTIONS"
    };

    private static final String[] ALLOWED_HEADERS = {
            "Content-Type", "Authorization"
    };

    @Override
    public void addCorsMappings(CorsRegistry registry) {

        registry.addMapping("/**")
                .allowedOrigins(ALLOWED_ORIGINS)
                .allowedMethods(ALLOWED_METHODS)
                .allowedHeaders(ALLOWED_HEADERS)
                .allowCredentials(false)
                .maxAge(3600);
    }
}
