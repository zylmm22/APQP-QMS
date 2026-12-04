package com.apqp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

/**
 * 跨域配置。
 *
 * <p>默认只允许本机开发地址；部署到内网/生产时用 {@code APQP_CORS_ORIGINS}
 * 给出实际来源（逗号分隔）。<b>不要</b>恢复成 {@code allowedOriginPatterns("*")}：
 * 配合 {@code allowCredentials(true)} 等于让任意站点都能在用户浏览器里带着凭证
 * 调用本系统接口并读回响应。</p>
 *
 * <p>本系统的登录态走请求头 {@code satoken}（前端存 localStorage），不依赖 Cookie，
 * 因此 {@code allowCredentials} 只在显式开了跨域白名单时才需要。这里保持 false：
 * 前端所有请求都用 {@code satoken} 头，浏览器不需要携带 Cookie。</p>
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    /** 逗号分隔的来源白名单；默认本机前端开发地址。 */
    @Value("${apqp.cors.allowed-origins:http://127.0.0.1:3000,http://localhost:3000}")
    private String allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);

        registry.addMapping("/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("satoken", "Content-Disposition")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
