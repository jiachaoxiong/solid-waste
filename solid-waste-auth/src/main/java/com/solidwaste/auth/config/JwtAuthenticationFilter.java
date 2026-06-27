package com.solidwaste.auth.config;

import com.solidwaste.auth.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;

/**
 * JWT 认证过滤器 —— 拦截所有非公开API请求，验证Token并设置登录态
 * <p>
 * 放行路径：
 * - /api/public/**  公开接口（门户、固废市场）
 * - /api/auth/**    认证接口（登录、注册）
 * - /v3/api-docs/**、/swagger-ui/**、/doc.html、/webjars/**  API文档
 * <p>
 * 其他请求（/api/producer/**、/api/disposer/**、/api/admin/**）必须携带有效JWT
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /** 无需认证的路径（白名单） */
    private static final String[] WHITELIST = {
            "/api/public/**",
            "/api/auth/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/doc.html",
            "/webjars/**"
    };

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        for (String pattern : WHITELIST) {
            if (pathMatcher.match(pattern, path)) {
                return true;  // 白名单路径，跳过此过滤器
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        // 1. 从请求头提取 Token
        String token = extractToken(request);
        if (token == null) {
            sendUnauthorized(response, "请先登录");
            return;
        }

        // 2. 验证 Token 有效性
        if (!jwtUtil.validateToken(token)) {
            sendUnauthorized(response, "登录已过期，请重新登录");
            return;
        }

        // 3. 获取用户信息并设置 Spring Security 上下文
        try {
            String userId = String.valueOf(jwtUtil.getUserIdFromToken(token));
            String role = jwtUtil.getRoleFromToken(token);

            // 构建认证对象（角色加 ROLE_ 前缀以适配 Spring Security）
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            userId,
                            null,
                            Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + role))
                    );
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (Exception e) {
            sendUnauthorized(response, "Token 无效");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /** 从 Authorization 请求头中提取 Bearer Token */
    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }

    /** 返回 401 未授权响应 */
    private void sendUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"" + message + "\",\"data\":null}");
    }
}
