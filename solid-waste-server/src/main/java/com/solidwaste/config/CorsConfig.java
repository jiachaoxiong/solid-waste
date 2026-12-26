package com.solidwaste.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.Arrays;
import java.util.List;

/**
 * 跨域配置（CORS） —— 允许受信任的前端域名跨域访问后端 API
 * <p>
 * 跨域资源共享（Cross-Origin Resource Sharing）是浏览器的安全机制。
 * 当前后端分离部署在不同域名/端口时，浏览器会阻止跨域请求，需要后端配置 CORS 策略。
 * <p>
 * 安全策略：
 * <ul>
 *   <li>仅允许白名单中的域名（默认值覆盖本地开发端口）</li>
 *   <li>生产环境通过 {@code CORS_ALLOWED_ORIGINS} 环境变量注入实际前端域名</li>
 *   <li>允许携带 Cookie 和认证信息（Authorization 头）</li>
 *   <li>预检请求（OPTIONS）缓存 1 小时，减少重复请求</li>
 * </ul>
 *
 * <p>
 * <b>关键设计</b>：
 * <ul>
 *   <li><b>为什么用白名单而不是通配符</b>：来源使用 {@link #allowedOrigins} 精确列举。
 *       本配置同时开启了 {@code allowCredentials(true)}，而按浏览器规范，
 *       「携带凭据的响应」<b>不允许</b>使用通配来源；一旦把来源写成 {@code "*"}，
 *       浏览器会直接拒绝该响应并报
 *       「Cannot use wildcard in Access-Control-Allow-Origin when credentials flag is included」。
 *       即这两项是<b>互斥</b>的，修改时不可只改其一。</li>
 *   <li><b>来源必须可配置</b>：此前是编译期常量，<b>生产换域名要改代码重新打包</b>，
 *       而 CORS 恰恰是「部署形态决定」而非「代码决定」的配置。现改为读取
 *       {@code app.cors.allowed-origins}（逗号分隔），dev 保留本地端口默认值，
 *       prod 由环境变量 {@code CORS_ALLOWED_ORIGINS} 注入。
 *       <b>prod 未注入时保持为空列表</b>：宁可跨域失败（显式报错），
 *       也不要静默放行一个意料之外的来源。</li>
 *   <li><b>与 Spring Security 的执行顺序（本次已修复）</b>：本 {@link CorsFilter} 曾是普通
 *       Servlet 过滤器 Bean 且<b>没有</b> {@code @Order}，按注册默认的最低优先级生效；
 *       而 Spring Security 过滤器链的默认 order 是 -100，会<b>更早</b>执行 ——
 *       即预检请求（OPTIONS）先进入安全链，被 {@code anyRequest().authenticated()} 拦成 401，
 *       浏览器表现为「跨域失败」而非 403，极难排查。
 *       现标注 {@link Order}({@link Ordered#HIGHEST_PRECEDENCE}) 让它抢在安全链之前处理预检。</li>
 *   <li><b>实际鉴权方式</b>：JWT 通过 {@code Authorization} 请求头传递，并不依赖 Cookie；
 *       这里放开凭据主要是为兼容后续可能引入的会话式调用，而非当前链路所必需。</li>
 * </ul>
 * <p>
 * <b>作用范围有限</b>：只对 {@code /api/**} 生效（见 {@link #corsFilter()}），
 * 静态资源、错误页（{@code /error}）等路径<b>不会</b>带上 CORS 响应头。
 * 若后续新增了不走 {@code /api} 前缀的接口，跨域会失败，需要同步扩展注册路径。
 * <p>
 * <b>注意（请求头与方法已收敛）</b>：{@code allowedMethods} 收敛为实际用到的
 * GET/POST/PUT/DELETE/PATCH/OPTIONS；{@code allowedHeaders} 收敛为
 * {@code Authorization}、{@code Content-Type} 与 {@code X-Requested-With}，
 * 不再是「全部放行」，以减小攻击面。
 *
 * @author solid-waste
 */
@Configuration
public class CorsConfig {

    /**
     * 允许跨域的前端源白名单 —— 由配置项 {@code app.cors.allowed-origins} 注入，逗号分隔
     * <p>
     * dev profile 默认覆盖常见前端开发端口：3000（React）、3001、5173（Vite）及 127.0.0.1 系列。
     * prod profile <b>不提供默认值</b>，必须由 {@code CORS_ALLOWED_ORIGINS} 注入。
     * <p>
     * 注意：浏览器比对来源时按「协议 + 主机 + 端口」三元组<b>严格全等</b>匹配，
     * 且不包含路径与结尾斜杠。因此：
     * <ul>
     *   <li>{@code http://localhost:3000} 与 {@code https://localhost:3000} 是两个不同来源；</li>
     *   <li>写成 {@code http://localhost:3000/}（带结尾斜杠）反而匹配不上；</li>
     *   <li>用 IP 访问时写 {@code localhost} 的白名单不生效，反之亦然。</li>
     * </ul>
     * <p>
     * 注意：这是<b>启动期</b>读取的配置，不是静态常量 —— 改动后需重启应用生效，
     * 仍无法热更新（项目未接入配置中心）。
     */
    @Value("${app.cors.allowed-origins:}")
    private String allowedOrigins;

    /**
     * 允许的 HTTP 方法 —— 收敛为项目实际用到的集合，不再是 {@code "*"}
     * <p>
     * OPTIONS 必须保留：它是浏览器自动发出的预检请求，不放行会导致跨域整体失败。
     */
    private static final List<String> ALLOWED_METHODS =
            List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS");

    /**
     * 允许的请求头 —— 收敛为必要项，不再是 {@code "*"}
     * <p>
     * Authorization 承载 JWT；Content-Type 承载 JSON / multipart；X-Requested-With
     * 供前端标记 AJAX 请求（部分库会自动附加）。新增自定义头时必须同步这里，
     * 否则该头会被浏览器在预检阶段拦掉。
     */
    private static final List<String> ALLOWED_HEADERS =
            List.of("Authorization", "Content-Type", "X-Requested-With");

    /**
     * 注册 CORS 过滤器 —— 对所有 /api/** 路径生效
     * <p>
     * 配置说明：
     * <ul>
     *   <li>allowedOrigins：来自配置的白名单域名</li>
     *   <li>allowedHeaders：仅必要的请求头</li>
     *   <li>allowedMethods：仅实际用到的 HTTP 方法</li>
     *   <li>allowCredentials：允许携带 Cookie 和 Authorization 头</li>
     *   <li>maxAge：预检请求缓存时间（秒），1小时</li>
     *   <li>exposedHeader：允许前端 JavaScript 读取的响应头</li>
     * </ul>
     *
     * <p>
     * 生命周期与线程安全：返回的是 Spring 单例 Bean，随上下文创建、随应用关闭销毁，
     * 进程内所有请求共用同一份跨域规则；配置在 Bean 创建完成后即视为只读，请勿在运行期修改。
     * <p>
     * 注意：{@code maxAge} 只作用于浏览器对<b>预检结果</b>的缓存。缓存有效期内即使后端改了白名单，
     * 已缓存该结果的浏览器仍会按旧策略放行或拦截；调试跨域问题时需强制刷新或清理浏览器缓存。
     * <p>
     * 注意：跨域响应中除少数简单响应头外，自定义响应头默认对前端 JS 不可见，
     * 这里的 {@code addExposedHeader("Authorization")} 就是为了让前端能读取后端下发的令牌。
     * 后续若新增需要前端读取的响应头，必须在本方法中一并暴露，否则前端读到的是 {@code null}。
     *
     * @return CorsFilter 实例
     */
    @Bean
    // ★ 必须抢在 Spring Security 过滤器链（默认 order = -100）之前执行：
    // 否则受保护路径的 OPTIONS 预检会先被 anyRequest().authenticated() 拦成 401。
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public CorsFilter corsFilter() {
        // 该 Bean 在应用启动时仅创建一次，因此下面每一项设置都等价于「全局跨域规则」
        CorsConfiguration config = new CorsConfiguration();

        // 仅允许白名单中的域名访问；配置为空时得到空列表（不放行任何跨域来源）
        config.setAllowedOrigins(parseOrigins());
        // 仅允许必要请求头（不再是 "*"）
        config.setAllowedHeaders(ALLOWED_HEADERS);
        // 仅允许实际用到的 HTTP 方法（不再是 "*"）
        config.setAllowedMethods(ALLOWED_METHODS);
        // 允许携带认证信息（Cookie、Authorization 头）
        // 注意：此项与「来源写成 *」互斥，后续改白名单时务必保留精确列举的写法
        config.setAllowCredentials(true);
        // 跨域预检请求（OPTIONS）缓存 1 小时，减少不必要的预检请求
        // 取值理由：太短会让每个非简单请求都多一次 OPTIONS 往返；太长则白名单调整后生效迟缓
        config.setMaxAge(3600L);
        // 允许前端 JavaScript 读取 Authorization 响应头
        config.addExposedHeader("Authorization");

        // 注册 CORS 配置，仅对 /api/** 路径生效
        // 之所以限定前缀而不是 "/**"：避免把跨域能力无差别开放给所有路径（含 /error、静态资源等），
        // 项目约定全部业务接口统一挂在 /api 前缀下，新增接口时请遵循该约定
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        // 交给 Spring 容器托管为单例，全局共享同一份配置
        return new CorsFilter(source);
    }

    /**
     * 解析逗号分隔的来源配置 —— 去除空白与空项
     * <p>
     * 配置为空或全是空白时返回<b>空列表</b>（而非抛异常）：
     * 应用应当正常启动，只是跨域请求会被浏览器拒绝 —— 这在「同源部署 / 网关代理」
     * 的形态下是完全正常的，不应因此启动失败。
     *
     * @return 来源列表，永不为 null
     */
    private List<String> parseOrigins() {
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            return List.of();
        }
        return Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }
}
