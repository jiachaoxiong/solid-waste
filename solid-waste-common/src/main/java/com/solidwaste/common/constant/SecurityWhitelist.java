package com.solidwaste.common.constant;

/**
 * 免认证路径白名单 —— Spring Security 授权规则与 JWT 认证过滤器共用的<b>唯一</b>定义。
 * <p>
 * <b>为什么必须共用</b>：请求要真正免认证，需同时满足两处：
 * <ol>
 *   <li>{@code JwtAuthenticationFilter#shouldNotFilter} —— 否则过滤器会先返回 401，根本走不到授权判断</li>
 *   <li>{@code SecurityConfig} 的 {@code requestMatchers(...).permitAll()} —— 否则会被 anyRequest().authenticated() 拦截</li>
 * </ol>
 * 此前两处各自维护一份白名单，新增 {@code /actuator/health} 时只改了 SecurityConfig，
 * 过滤器仍返回 401，导致健康检查实际不可用。统一到本常量可从根本上避免再次不一致。
 *
 * @author solid-waste
 */
public final class SecurityWhitelist {

    /**
     * 无需认证即可访问的路径（Ant 风格，支持 ** 通配符）
     */
    public static final String[] PUBLIC_PATHS = {
            // ===== 业务公开接口 =====
            "/api/public/**",      // 公开门户接口（固废市场、公开详情）
            "/api/auth/**",        // 登录、注册
            // ===== API 文档 =====
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/doc.html",
            "/webjars/**",
            // ===== 健康检查（容器探针 / 负载均衡）=====
            // 仅暴露聚合状态，不返回组件明细（见 application.yml 的 show-details: never）
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info"
    };

    private SecurityWhitelist() {
        // 常量类禁止实例化
    }
}
