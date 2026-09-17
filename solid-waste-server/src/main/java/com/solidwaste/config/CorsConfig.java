package com.solidwaste.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * 跨域配置（CORS） —— 允许受信任的前端域名跨域访问后端 API
 * <p>
 * 跨域资源共享（Cross-Origin Resource Sharing）是浏览器的安全机制。
 * 当前后端分离部署在不同域名/端口时，浏览器会阻止跨域请求，需要后端配置 CORS 策略。
 * <p>
 * 安全策略：
 * <ul>
 *   <li>仅允许白名单中的域名（开发环境 localhost 系列）</li>
 *   <li>生产环境部署前应将 ALLOWED_ORIGINS 替换为实际的前端域名</li>
 *   <li>允许携带 Cookie 和认证信息（Authorization 头）</li>
 *   <li>预检请求（OPTIONS）缓存 1 小时，减少重复请求</li>
 * </ul>
 *
 * @author solid-waste
 */
@Configuration
public class CorsConfig {

    /**
     * 允许跨域的前端源白名单 —— 仅这些域名可以跨域访问后端 API
     * <p>
     * 覆盖常见前端开发端口：3000（React）、3001、5173（Vite）
     */
    private static final List<String> ALLOWED_ORIGINS = List.of(
            "http://localhost:3000",
            "http://localhost:3001",
            "http://localhost:5173",
            "http://127.0.0.1:3000",
            "http://127.0.0.1:3001"
    );

    /**
     * 注册 CORS 过滤器 —— 对所有 /api/** 路径生效
     * <p>
     * 配置说明：
     * <ul>
     *   <li>allowedOrigins：白名单域名，生产环境需修改为实际域名</li>
     *   <li>allowedHeaders：允许所有请求头</li>
     *   <li>allowedMethods：允许所有 HTTP 方法（GET/POST/PUT/DELETE 等）</li>
     *   <li>allowCredentials：允许携带 Cookie 和 Authorization 头</li>
     *   <li>maxAge：预检请求缓存时间（秒），1小时</li>
     *   <li>exposedHeader：允许前端 JavaScript 读取的响应头</li>
     * </ul>
     *
     * @return CorsFilter 实例
     */
    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();

        // 仅允许白名单中的域名访问（生产环境需修改为实际域名）
        config.setAllowedOrigins(ALLOWED_ORIGINS);
        // 允许所有请求头
        config.addAllowedHeader("*");
        // 允许所有 HTTP 方法
        config.addAllowedMethod("*");
        // 允许携带认证信息（Cookie、Authorization 头）
        config.setAllowCredentials(true);
        // 跨域预检请求（OPTIONS）缓存 1 小时，减少不必要的预检请求
        config.setMaxAge(3600L);
        // 允许前端 JavaScript 读取 Authorization 响应头
        config.addExposedHeader("Authorization");

        // 注册 CORS 配置，仅对 /api/** 路径生效
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return new CorsFilter(source);
    }
}
