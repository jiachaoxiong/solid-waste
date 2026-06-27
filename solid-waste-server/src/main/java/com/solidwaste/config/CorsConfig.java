package com.solidwaste.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/**
 * 跨域配置 —— 仅允许受信任的前端域名访问
 * 开发环境允许 localhost 系列，生产环境应配置具体域名
 */
@Configuration
public class CorsConfig {

    /** 允许跨域的前端源（开发环境 + 生产环境） */
    private static final List<String> ALLOWED_ORIGINS = List.of(
            "http://localhost:3000",
            "http://localhost:3001",
            "http://localhost:5173",
            "http://127.0.0.1:3000",
            "http://127.0.0.1:3001"
    );

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();

        // 仅允许受信任的域名（生产环境改为具体域名）
        config.setAllowedOrigins(ALLOWED_ORIGINS);
        config.addAllowedHeader("*");
        config.addAllowedMethod("*");
        config.setAllowCredentials(true);
        // 跨域预检缓存 1 小时
        config.setMaxAge(3600L);
        // 允许前端读取 Authorization 响应头
        config.addExposedHeader("Authorization");

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return new CorsFilter(source);
    }
}
