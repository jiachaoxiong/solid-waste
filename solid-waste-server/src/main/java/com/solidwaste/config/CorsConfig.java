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
 * <p>
 * <b>关键设计</b>：
 * <ul>
 *   <li><b>为什么用白名单而不是通配符</b>：来源使用下面的 {@code ALLOWED_ORIGINS} 精确列举。
 *       本配置同时开启了 {@code allowCredentials(true)}，而按浏览器规范，
 *       「携带凭据的响应」<b>不允许</b>使用通配来源；一旦把来源写成 {@code "*"}，
 *       浏览器会直接拒绝该响应并报
 *       「Cannot use wildcard in Access-Control-Allow-Origin when credentials flag is included」。
 *       即这两项是<b>互斥</b>的，修改时不可只改其一。</li>
 *   <li><b>与 Spring Security 的执行顺序（需留意）</b>：本 {@link CorsFilter} 是普通的
 *       Servlet 过滤器 Bean，本类<b>没有</b>为它指定 {@code @Order}，因此按注册默认的最低优先级生效；
 *       而 Spring Security 过滤器链的默认 order 是 -100，会<b>更早</b>执行 ——
 *       即预检请求（OPTIONS）很可能是先进入安全链、之后才到达本过滤器。
 *       再叠加安全配置未显式放行 OPTIONS、兜底规则为 {@code anyRequest().authenticated()}，
 *       受保护路径的预检请求存在被 401 拒绝的风险（届时浏览器会表现为跨域失败）。
 *       排查时应先看浏览器 Network 面板中该 OPTIONS 请求的状态码；
 *       若确实被拦，可行做法是给本 Bean 加 {@code @Order(Ordered.HIGHEST_PRECEDENCE)}
 *       或在安全配置中启用 {@code http.cors(...)}。
 *       另外，开发环境前端常通过 Vite 代理转发请求，此时请求同源、根本不触发 CORS，
 *       该问题会被掩盖，只有在前后端真正分域部署时才会暴露。</li>
 *   <li><b>实际鉴权方式</b>：JWT 通过 {@code Authorization} 请求头传递，并不依赖 Cookie；
 *       这里放开凭据主要是为兼容后续可能引入的会话式调用，而非当前链路所必需。</li>
 * </ul>
 * <p>
 * <b>作用范围有限</b>：只对 {@code /api/**} 生效（见 {@link #corsFilter()}），
 * 静态资源、错误页（{@code /error}）等路径<b>不会</b>带上 CORS 响应头。
 * 若后续新增了不走 {@code /api} 前缀的接口，跨域会失败，需要同步扩展注册路径。
 * <p>
 * <b>注意（生产环境加固）</b>：当前允许了所有请求头与所有 HTTP 方法，属于开发期的宽松策略。
 * 上线前建议把 {@code allowedMethods} 收敛为实际用到的方法集合，
 * 并把 {@code allowedHeaders} 收敛为 {@code Authorization}、{@code Content-Type} 等必要项，
 * 以减小攻击面。
 *
 * @author solid-waste
 */
@Configuration
public class CorsConfig {

    /**
     * 允许跨域的前端源白名单 —— 仅这些域名可以跨域访问后端 API
     * <p>
     * 覆盖常见前端开发端口：3000（React）、3001、5173（Vite）
     * <p>
     * 注意：这是<b>静态常量</b>，改动后必须重新编译并重启应用才会生效，
     * 无法通过配置中心热更新；若希望运维期可调整，应改为读取配置文件中的自定义项。
     * <p>
     * 注意：浏览器比对来源时按「协议 + 主机 + 端口」三元组<b>严格全等</b>匹配，
     * 且不包含路径与结尾斜杠。因此：
     * <ul>
     *   <li>{@code http://localhost:3000} 与 {@code https://localhost:3000} 是两个不同来源；</li>
     *   <li>写成 {@code http://localhost:3000/}（带结尾斜杠）反而匹配不上；</li>
     *   <li>用 IP 访问时写 {@code localhost} 的白名单不生效，反之亦然 ——
     *       这就是同时列出 127.0.0.1 系列的原因。</li>
     * </ul>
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
    public CorsFilter corsFilter() {
        // 该 Bean 在应用启动时仅创建一次，因此下面每一项设置都等价于「全局跨域规则」
        CorsConfiguration config = new CorsConfiguration();

        // 仅允许白名单中的域名访问（生产环境需修改为实际域名）
        config.setAllowedOrigins(ALLOWED_ORIGINS);
        // 允许所有请求头
        config.addAllowedHeader("*");
        // 允许所有 HTTP 方法
        config.addAllowedMethod("*");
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
}
