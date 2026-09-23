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
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>数组中全部是 <b>Ant 风格</b>路径，{@code **} 可跨多层路径匹配，{@code *} 只匹配一层。
 *       新增规则时务必确认两个使用点都只引用本常量，不要再写第二份字面量。</li>
 *   <li>{@code public static final} 只保证<b>引用</b>不可变，数组<b>元素仍可被修改</b>
 *       （如 {@code PUBLIC_PATHS[0] = "/**"}）—— 这会让整个系统失去鉴权，
 *       代码评审时应把对数组元素的写入视为高危改动。</li>
 *   <li>白名单是「认证豁免」而非「授权豁免」：放行只代表不校验 JWT，
 *       接口内部若需要身份，仍应通过 {@code CurrentUserUtil#getUserIdOrNull} 可选读取。</li>
 *   <li>不要在此加入业务数据接口，尤其不能出现 {@code /api/**} 这类过宽的通配，
 *       否则所有业务接口都会对外裸奔。</li>
 * </ul>
 *
 * @author solid-waste
 */
public final class SecurityWhitelist {

    /**
     * 无需认证即可访问的路径（Ant 风格，支持 ** 通配符）
     * <p>
     * 由 {@code JwtAuthenticationFilter} 与 {@code SecurityConfig} 共同读取，
     * 单向只读；元素的顺序不影响匹配结果（逐条匹配，任一命中即放行）。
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

    /**
     * 私有构造器 —— 常量类禁止实例化，只需要通过类名访问静态数组
     */
    private SecurityWhitelist() {
        // 常量类禁止实例化
    }
}
