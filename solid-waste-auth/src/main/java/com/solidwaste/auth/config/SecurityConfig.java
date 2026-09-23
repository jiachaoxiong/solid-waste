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
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态会话</b>：{@code SessionCreationPolicy.STATELESS} 表示 Spring Security
 *       <b>既不创建也不读取</b> HttpSession，登录态只存在于 JWT 中。
 *       因此不能使用 {@code sessionManagement} 的并发会话控制、会话固定攻击防护等依赖 Session 的能力。</li>
 *   <li><b>白名单单一来源</b>：免认证路径只引用 {@link SecurityWhitelist#PUBLIC_PATHS}，
 *       与 {@link JwtAuthenticationFilter} 共用。请求要真正免认证，
 *       必须<b>同时</b>满足"过滤器不拦"和"授权规则放行"，两处一旦不一致就会出现
 *       "过滤器先返回 401"或"被 anyRequest() 拦下"的诡异现象。</li>
 *   <li><b>角色前缀约定</b>：{@code hasRole("ADMIN")} 实际要求权限为 {@code ROLE_ADMIN}，
 *       而过滤器写入的正是 {@code "ROLE_" + role}，两边必须成对理解；
 *       若改用 {@code hasAuthority(...)} 则<b>不会</b>自动加前缀。</li>
 *   <li><b>两级权限控制</b>：URL 级别（本类）与方法级别（{@code @EnableMethodSecurity}）并存；
 *       URL 规则在过滤器链中生效，方法级注解在 DispatcherServlet 内生效，
 *       两者拦截时机不同，越权时的表现也不同（见下方注意事项）。</li>
 * </ul>
 * <p>
 * <b>注意（排障时最容易踩的坑）</b>
 * <ul>
 *   <li>本类<b>没有配置</b> {@code exceptionHandling}（认证入口点 / 拒绝处理器），
 *       也没有配置 CORS 与登出逻辑。因此"已登录但角色不足"的请求由 Spring Security 默认处理器
 *       直接返回 <b>403 且响应体为空</b>，而不是统一的 {@code Result} JSON ——
 *       前端若只解析响应体，这里会拿到 undefined。</li>
 *   <li>"未携带 Token"不会走到 Security 的授权判断：{@code JwtAuthenticationFilter}
 *       会先行返回 401，所以本类的 {@code anyRequest().authenticated()} 实际只对
 *       "认证成功但角色不匹配"以及白名单内的请求起作用。</li>
 *   <li>{@code requestMatchers} 是<b>按声明顺序</b>匹配、首个命中即生效的，
 *       因此通用规则必须放在具体规则之后；新增规则时不要插到 {@code anyRequest()} 后面（那是无效的）。</li>
 *   <li>CSRF 被禁用是前后端分离 + JWT 场景的正确取舍：Token 放在请求头中，
 *       浏览器不会自动携带，天然不受 CSRF 影响；但若将来改用 Cookie 存 Token，必须重新开启。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity  // 启用 @PreAuthorize 注解支持，允许在方法级别进行权限控制
public class SecurityConfig {

    /**
     * JWT 认证过滤器 —— 提前完成认证的关键组件
     * <p>
     * 本类使用的是<b>显式构造器注入</b>（而非 {@code @RequiredArgsConstructor} 或字段注入）：
     * 依赖关系一目了然，也便于在测试中直接 new 出配置对象；字段声明为 final 保证不可变。
     */
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    /**
     * 构造器 —— 注入 JWT 认证过滤器
     * <p>
     * 本类只有一个构造器，因此无需 {@code @Autowired} 也能自动完成注入；
     * 若将来新增构造器，必须显式标注 {@code @Autowired}，否则容器无法判断该用哪一个。
     *
     * @param jwtAuthenticationFilter JWT 认证过滤器 Bean，不可为 null（缺失时应用启动即失败）
     */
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
     * <p>
     * <b>注意</b>：本 Bean 目前<b>并没有被认证流程使用</b> ——
     * {@code AuthServiceImpl} 自己 {@code new} 了一个同类型的编码器。
     * 也就是说，调整这里的强度<b>不会</b>影响注册与登录。
     * 好在 BCrypt 的算法与成本因子都记录在密文里，两个实例之间可以互相校验，
     * 因此不会出现"换编码器后老密码无法登录"的问题；但若要统一参数，应把服务实现改为注入本 Bean。
     *
     * @return BCryptPasswordEncoder 实例，无状态且线程安全，可安全地全局复用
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
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>过滤器位置选在 {@link UsernamePasswordAuthenticationFilter} <b>之前</b>：
     *       后者会尝试从表单参数读取用户名密码，本系统并不使用表单登录；
     *       只要在它之前完成认证，后续所有基于"已认证身份"的判断都能正常工作。</li>
     *   <li>本方法在应用启动时只执行一次，返回的过滤器链随后被所有请求复用。
     *       方法体内是"配置"而不是"请求处理"，<b>不要</b>在这里写业务逻辑或查库操作。</li>
     *   <li>未额外配置 exceptionHandling / cors / logout，这些行为全部取 Spring Security 默认值：
     *       角色不足时返回空体的 403，跨域请求不会被处理（依赖前端同源部署或网关代理）。</li>
     * </ul>
     *
     * @param http HttpSecurity 配置构建器，由 Spring 注入，不可为 null
     * @return 安全过滤器链，非 null
     * @throws Exception 配置项非法（如路径模式写错）或构建失败时抛出，会导致应用启动失败
     */
    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // 禁用 CSRF 保护 —— 前后端分离 + JWT 无状态认证场景下不需要
            // 前提是 Token 由前端放在 Authorization 头中；若改为 Cookie 存储则必须重新开启
            .csrf(AbstractHttpConfigurer::disable)
            // 无状态会话管理 —— 不创建 Session，仅依赖 JWT
            // 该策略下不会向响应写入 JSESSIONID，也不提供并发会话控制等依赖 Session 的能力
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // 注册 JWT 认证过滤器 —— 在 Spring Security 标准认证过滤器之前执行
            // 放在过滤器链内部（而非更靠前的容器层），OncePerRequestFilter 的去重机制才能正常生效
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            // URL 级别的权限控制
            // 规则按声明顺序匹配、首个命中即生效，因此兜底的 anyRequest 必须放在最后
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
