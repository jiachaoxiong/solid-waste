package com.solidwaste.auth.config;

import com.solidwaste.common.constant.SecurityWhitelist;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 安全配置 —— 配置认证规则、权限控制和密码加密策略
 * <p>
 * 安全策略：
 * <ul>
 *   <li><b>无状态会话</b>：禁用 Session，使用 JWT 无状态认证，适合分布式部署</li>
 *   <li><b>禁用 CSRF</b>：前后端分离架构下不需要 CSRF 保护</li>
 *   <li><b>URL 级别权限控制</b>：按请求路径前缀限制角色访问</li>
 *   <li><b>方法级别权限控制</b>：通过 @EnableMethodSecurity 启用 @PreAuthorize 注解</li>
 * </ul>
 * <p>
 * 认证流程：请求 → JwtAuthenticationFilter（提取并验证Token）→ 角色校验 → 业务处理
 * <p>
 * 访问规则：
 * <ul>
 *   <li>/api/public/** —— 无需认证（公开门户接口）</li>
 *   <li>/api/auth/** —— 无需认证（登录注册接口）</li>
 *   <li>/api/admin/** —— 需要 ADMIN 角色</li>
 *   <li>/api/producer/** —— 需要 PRODUCER 角色</li>
 *   <li>/api/disposer/** —— 需要 DISPOSER 角色</li>
 *   <li>API文档路径 —— 无需认证</li>
 *   <li>/actuator/health、/actuator/info —— 无需认证（供探针与监控调用）</li>
 *   <li>其他路径 —— 需要认证（任意角色）</li>
 * </ul>
 *
 * @author solid-waste
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity  // 启用 @PreAuthorize 注解支持，允许在方法级别进行权限控制
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    /**
     * 密码编码器 —— 使用 BCrypt 算法进行单向哈希加密
     * <p>
     * BCrypt 特点：
     * <ul>
     *   <li>内置盐值（Salt），每次加密结果不同</li>
     *   <li>计算速度慢，能有效抵御暴力破解</li>
     *   <li>默认 strength=10（2^10 轮哈希迭代）</li>
     * </ul>
     *
     * @return BCryptPasswordEncoder 实例
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 安全过滤器链 —— 核心安全配置
     * <p>
     * 配置要点：
     * <ol>
     *   <li>禁用 CSRF（前后端分离 + JWT 场景无需此保护）</li>
     *   <li>设为无状态会话（STATELESS），不创建 HttpSession</li>
     *   <li>JWT 过滤器在 UsernamePasswordAuthenticationFilter 之前执行，提前完成认证</li>
     *   <li>按 URL 前缀进行角色权限控制</li>
     *   <li>API 文档路径放行</li>
     * </ol>
     *
     * @param http HttpSecurity 配置构建器
     * @return 安全过滤器链
     * @throws Exception 配置异常
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // 禁用 CSRF 保护 —— 前后端分离 + JWT 无状态认证场景下不需要
            .csrf(AbstractHttpConfigurer::disable)
            // 无状态会话管理 —— 不创建 Session，仅依赖 JWT
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // 注册 JWT 认证过滤器 —— 在 Spring Security 标准认证过滤器之前执行
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            // URL 级别的权限控制
            .authorizeHttpRequests(auth -> auth
                // ===== 免认证路径 =====
                // 与 JwtAuthenticationFilter 共用同一份白名单定义：
                // 过滤器侧负责「是否跳过 Token 校验」，此处负责「授权规则」，两处必须一致
                .requestMatchers(SecurityWhitelist.PUBLIC_PATHS).permitAll()
                // ===== 角色权限控制 =====
                .requestMatchers("/api/admin/**").hasRole("ADMIN")       // 仅管理员
                .requestMatchers("/api/producer/**").hasRole("PRODUCER") // 仅产生企业
                .requestMatchers("/api/disposer/**").hasRole("DISPOSER") // 仅处置企业
                // ===== 兜底规则 =====
                .anyRequest().authenticated()  // 其他所有请求至少需要登录
            );
        return http.build();
    }
}
