package com.solidwaste.auth.config;

import com.solidwaste.auth.util.JwtUtil;
import com.solidwaste.common.constant.SecurityWhitelist;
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
 * 放行路径统一取自 {@link SecurityWhitelist#PUBLIC_PATHS}，与 SecurityConfig 的授权规则共用同一份定义。
 * <p>
 * 其他请求（/api/producer/**、/api/disposer/**、/api/admin/**）必须携带有效 JWT
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>无状态会话</b>：认证结果只写入当前请求线程的
 *       {@code SecurityContextHolder}（ThreadLocal），<b>不创建 HttpSession</b>，
 *       与 SecurityConfig 的 {@code STATELESS} 策略一致。请求结束后上下文由 Spring Security 自动清理，
 *       本类<b>无需也不应</b>手动清理，更不能把身份缓存到静态字段里复用。</li>
 *   <li><b>白名单机制</b>：{@link #WHITELIST} 直接引用
 *       {@link SecurityWhitelist#PUBLIC_PATHS}，通过 {@link #shouldNotFilter} 让这些路径<b>完全跳过</b>
 *       本过滤器。注意"跳过"意味着这些接口拿不到登录态 —— 公开接口若想识别登录用户，
 *       只能自行解析 Token（参考 {@code CurrentUserUtil#getUserIdOrNull} 的用法）。</li>
 *   <li><b>身份写入约定</b>：principal 存的是 userId 的<b>字符串</b>，
 *       authority 是 {@code ROLE_ + 角色}，这是下游
 *       {@link com.solidwaste.common.util.CurrentUserUtil} 与 {@code hasRole(...)} 规则能正常工作的前提。</li>
 *   <li><b>失败响应不走全局异常处理器</b>：过滤器在 DispatcherServlet 之前执行，
 *       抛出的异常不会被 {@code @RestControllerAdvice} 捕获，因此这里必须自己写响应体
 *       （见 {@link #sendUnauthorized}），否则会得到容器默认的 HTML 错误页。</li>
 * </ul>
 * <p>
 * <b>注意（安全边界，评估时务必知道）</b>
 * <ul>
 *   <li>本过滤器<b>只验签名</b>，<b>不查库</b>：不校验用户是否仍存在、是否已逻辑删除、
 *       {@code status} 是否被改为禁用，也不校验角色是否被调整过。
 *       因此"禁用账号 / 修改角色"只在<b>下次登录</b>时生效，旧 Token 在 24 小时有效期内仍然畅通。
 *       需要即时生效必须引入黑名单或 Token 版本号。</li>
 *   <li>无 Token 刷新与主动注销能力：客户端删除本地 Token 只是"看不见"，服务端依然认它。</li>
 * </ul>
 * <p>
 * <b>注意（工程细节）</b>：本类同时被 {@code @Component} 注解并被 SecurityConfig
 * {@code addFilterBefore} 注册进 Spring Security 过滤器链。作为 Bean，它还会被 Spring Boot
 * 自动注册到 Servlet 容器（对所有请求生效），于是同一个过滤器存在"两处注册"。
 * 之所以没有出现重复认证，是因为父类 {@link OncePerRequestFilter} 用请求属性保证
 * 每个请求只执行一次；若将来去掉继承关系，这一点会立刻变成隐蔽的线上问题。
 *
 * @author solid-waste
 */
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /**
     * JWT 工具类 —— 用于 Token 的解析和验证
     * <p>
     * 由 {@code @RequiredArgsConstructor} 通过构造器注入；声明为 final 保证依赖不可变，
     * 配合无状态设计使本过滤器可以安全地被并发调用。
     */
    private final JwtUtil jwtUtil;

    /**
     * Ant 风格路径匹配器 —— 用于白名单路径的模糊匹配（支持 ** 通配符）
     */
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /**
     * 无需认证的路径白名单 —— 这些路径跳过 JWT 认证。
     * <p>
     * 直接引用 {@link SecurityWhitelist#PUBLIC_PATHS}，与 SecurityConfig 的授权规则共用同一份定义。
     * 此前两处各自维护白名单，新增 /actuator/health 时只改了 SecurityConfig，过滤器仍先返回 401，
     * 导致健康检查实际不可用。
     */
    private static final String[] WHITELIST = SecurityWhitelist.PUBLIC_PATHS;

    /**
     * 判断当前请求是否应跳过此过滤器
     * <p>
     * 如果请求路径匹配白名单中任意一项，则跳过 JWT 认证直接放行
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>取的是 {@code getServletPath()}（相对上下文路径），<b>不含</b> {@code server.servlet.context-path}；
     *       若将来给应用加了 context-path，白名单模式仍需按"去掉前缀后的路径"书写。</li>
     *   <li>被跳过的路径<b>不会</b>写入任何登录态。因此公开接口内调用
     *       {@code CurrentUserUtil#getUserId()} 会抛 401；要"可选登录"必须用
     *       {@code getUserIdOrNull()} 并自行解析 Token。</li>
     *   <li>白名单是<b>前缀式放行</b>，例如 {@code /api/auth/**} 会一并放行
     *       {@code /api/auth/current} 这类其实需要身份校验的接口 —— 那类接口的校验必须由自身完成。</li>
     *   <li>匹配用的是 Ant 风格：{@code **} 可跨多层路径，{@code *} 只匹配一层；
     *       逐条匹配直到命中，顺序不影响结果。</li>
     * </ul>
     *
     * @param request HTTP 请求对象，由过滤器链传入，不可为 null
     * @return true-跳过过滤器（白名单路径），false-继续执行过滤器
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // getServletPath 返回的是应用内路径，不含域名与 context-path
        String path = request.getServletPath();
        for (String pattern : WHITELIST) {
            if (pathMatcher.match(pattern, path)) {
                return true;  // 白名单路径，跳过此过滤器
            }
        }
        return false;
    }

    /**
     * 过滤器主逻辑 —— 提取并校验 Token，把身份写入 Spring Security 上下文后放行
     * <p>
     * 处理顺序：提取 Token → 验签与过期校验 → 解析 userId/role 并构建认证对象 → 交给后续过滤器链。
     * 任一环节失败都<b>立即返回 401 并终止请求</b>，不继续调用 {@code filterChain}。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>只在 {@link #shouldNotFilter} 返回 false 时才会执行，因此白名单路径走不到这里。</li>
     *   <li>写入上下文的认证对象<b>不包含密码</b>（credentials 传 null），因为 JWT 场景下无需再次凭据；
     *       {@code setAuthenticated(true)} 由该构造器自动完成（三参构造器会置为已认证）。</li>
     *   <li>本方法不查数据库：Token 有效即视为已登录，
     *       因此账号被禁用、被删除、角色被修改都不会使已有 Token 失效。</li>
     *   <li>catch 分支捕获的是 {@code Exception}，会把解析过程中的任何异常（含潜在的
     *       {@code NumberFormatException}）统一转成 401；好处是不会漏出 500，
     *       代价是真实故障原因只在响应文案上体现为"Token 无效"，
     *       排查时需要在日志中手动确认（本方法当前<b>没有</b>打印日志）。</li>
     *   <li>未显式清理 {@code SecurityContextHolder}：Spring Security 的上下文过滤器
     *       会在请求结束时统一清理 ThreadLocal，此处无需干预。</li>
     * </ul>
     *
     * @param request     HTTP 请求对象，不可为 null
     * @param response    HTTP 响应对象，用于在认证失败时写出 401 响应体
     * @param filterChain 过滤器链，认证通过后必须调用 {@code doFilter} 让请求继续流转
     * @throws ServletException 后续过滤器/业务处理抛出的 Servlet 异常
     * @throws IOException      写出响应或读取请求时发生 I/O 错误
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        // 1. 从请求头提取 Token
        // 注意：只认严格的 "Bearer " 前缀，缺失前缀会被当作"未携带 Token"处理
        String token = extractToken(request);
        if (token == null) {
            // 立刻短路返回，避免未认证请求进入业务代码
            sendUnauthorized(response, "请先登录");
            return;
        }

        // 2. 验证 Token 有效性
        // validateToken 内部吞掉所有 JJWT 异常，这里只能拿到布尔值，无法区分"过期"与"被篡改"
        if (!jwtUtil.validateToken(token)) {
            sendUnauthorized(response, "登录已过期，请重新登录");
            return;
        }

        // 3. 获取用户信息并设置 Spring Security 上下文
        try {
            // principal 约定为 userId 的字符串形式，下游 CurrentUserUtil 依赖该约定做类型转换
            String userId = String.valueOf(jwtUtil.getUserIdFromToken(token));
            // role 缺失时这里是 null，拼出来会变成 "ROLE_null"（见下一行），不会抛异常但权限必然不足
            String role = jwtUtil.getRoleFromToken(token);

            // 构建认证对象（角色加 ROLE_ 前缀以适配 Spring Security）
            // 权限用 singletonList 而非可变集合：认证对象会被并发读取，只读集合更安全
            // credentials 传 null：JWT 场景无需再次校验凭据，也避免把密码之类的东西放进上下文
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            userId,
                            null,
                            Collections.singletonList(new SimpleGrantedAuthority("ROLE_" + role))
                    );
            // 写入当前线程的安全上下文；后续 Controller 可通过 CurrentUserUtil 读取
            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (Exception e) {
            // 走到这里说明验签已通过但声明内容有问题（如 sub 不是数字）
            // 返回 401 而不是 500：对客户端而言"Token 不可用"的统一处理就是重新登录
            sendUnauthorized(response, "Token 无效");
            return;
        }

        // 认证成功，放行到后续过滤器与业务处理
        filterChain.doFilter(request, response);
    }

    /**
     * 从 Authorization 请求头中提取 Bearer Token
     * <p>
     * <b>注意</b>：前缀匹配<b>大小写敏感</b>且严格要求"Bearer"后跟<b>一个</b>空格——
     * {@code "bearer xxx"}、{@code "Bearer  xxx"}（两个空格）、{@code "Token xxx"}
     * 都会被判为"未携带 Token"，最终返回 401"请先登录"，
     * 前端排查时应优先核对该头的字面格式。
     *
     * @param request HTTP 请求对象，不可为 null
     * @return 去掉 "Bearer " 前缀后的裸 JWT；请求头缺失或格式不符时返回 null
     */
    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            // 7 = "Bearer ".length()，直接截取而非替换，避免 Token 中恰好含该子串时被误删
            return header.substring(7);
        }
        // 不抛异常而是返回 null，由调用方统一给出 401，保持错误处理路径唯一
        return null;
    }

    /**
     * 返回 401 未授权响应
     * <p>
     * 手工拼装与 {@link com.solidwaste.common.Result} 结构一致的 JSON
     * （{@code code / message / data}），使前端拦截器无需为过滤器单独写一套解析逻辑。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>{@code message} 目前全部是<b>代码内写死的常量</b>，不含用户输入，
     *       因此直接字符串拼接不会造成 JSON 注入。若将来允许把外部内容拼进来，
     *       必须改为 JSON 序列化（否则引号/反斜杠会破坏报文结构）。</li>
     *   <li>这里写的是 HTTP 401 <b>且</b>响应体 code=401，两者一致；
     *       而 Controller 层抛出的业务异常是 HTTP 200 + code=401，
     *       前端判断登录态时需要同时覆盖这两种情况。</li>
     *   <li>方法执行完毕后调用方立即 return，不再继续过滤器链，因此响应体不会被重复写入。</li>
     * </ul>
     *
     * @param response HTTP 响应对象，不可为 null
     * @param message  返回给前端的提示文案，须为常量、不可包含未转义的用户输入
     * @throws IOException 向响应输出流写数据失败时抛出
     */
    private void sendUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        // 显式指定 charset，防止中文提示在部分浏览器/客户端上乱码
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"" + message + "\",\"data\":null}");
    }
}
