package com.solidwaste;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.cache.annotation.EnableCaching;

/**
 * 京津冀典型固废综合管理系统 —— Spring Boot 启动入口
 * <p>
 * 系统概述：面向京津冀区域的固废产生、运输、处置全流程管理平台
 * <p>
 * 系统模块：
 * <ul>
 *   <li><b>solid-waste-common</b> —— 公共模块（基础实体、统一响应、工具类、枚举）</li>
 *   <li><b>solid-waste-auth</b> —— 认证模块（用户登录、注册、JWT 签发）</li>
 *   <li><b>solid-waste-enterprise</b> —— 企业管理模块（产生企业和处置企业信息管理）</li>
 *   <li><b>solid-waste-waste</b> —— 固废管理模块（固废信息发布和管理）</li>
 *   <li><b>solid-waste-disposal</b> —— 处置方案模块（处置方案制定和管理）</li>
 *   <li><b>solid-waste-transport</b> —— 运输管理模块（运输方案制定和管理）</li>
 *   <li><b>solid-waste-statistics</b> —— 统计分析模块（数据看板和统计报表）</li>
 *   <li><b>solid-waste-ai</b> —— AI 智能模块（智能推荐和匹配算法）</li>
 *   <li><b>solid-waste-server</b> —— 启动模块（配置聚合和应用入口）</li>
 * </ul>
 * <p>
 * 核心注解说明：
 * <ul>
 *   <li>{@code @SpringBootApplication(scanBasePackages = "com.solidwaste")} —— 扫描所有子模块的组件</li>
 *   <li>{@code exclude = UserDetailsServiceAutoConfiguration.class} —— 关闭 Spring Security
 *       的默认内存用户自动配置。本项目鉴权完全基于 JWT，若不排除，容器内会被注册一个
 *       用户名 {@code user} 的默认账号，且随机密码会打印到启动日志中，属于不应存在的入口</li>
 *   <li>{@code @MapperScan("com.solidwaste.**.mapper")} —— 扫描所有子模块的 MyBatis Mapper 接口</li>
 *   <li>{@code @EnableCaching} —— 启用 Spring Cache 缓存支持</li>
 * </ul>
 *
 * <p>
 * <b>启动与运行约定</b>：
 * <ul>all
 *   <li><b>包位置不可移动</b>：{@code scanBasePackages = "com.solidwaste"} 是本类的组件扫描根包，
 *       本类恰好位于 {@code com.solidwaste} 下。若把本类挪到其它包（例如 {@code com.solidwaste.server}），
 *       虽仍能启动，但各子模块的 {@code @Service}/{@code @Component} 可能扫不到，
 *       表现为启动时报「No qualifying bean of type ...」这类难以定位的错误。</li>
 *   <li><b>聚合启动形态</b>：各业务模块以普通 Maven 依赖方式被本模块引入，
 *       最终只有一个 Spring 上下文、一个 JVM 进程，模块之间是方法级调用而非远程调用，
 *       因此跨模块协作应通过公开的 Service 接口，避免直接依赖对方的实现细节而形成循环依赖。</li>
 *   <li><b>端口与文档地址</b>：内嵌 Tomcat 默认监听 8080，实际取值以
 *       {@code application.yml} 的 {@code server.port} 为准，不要在本类硬编码端口。</li>
 * </ul>
 * <p>
 * <b>为什么必须排除 UserDetailsServiceAutoConfiguration</b>：<br>
 * 认证模块（solid-waste-auth）引入了 {@code spring-boot-starter-security} 以复用
 * BCrypt 密码编码器与过滤器链，但本项目并未采用 Spring Security 的表单登录/内存用户体系。
 * {@code UserDetailsServiceAutoConfiguration} 会在「类路径存在 Security 且容器中没有自定义
 * {@code UserDetailsService}」时生效，向容器注册一个用户名为 {@code user} 的
 * {@code InMemoryUserDetailsManager}，并把随机生成的密码以 WARN 级别打印到启动日志。
 * 这会带来两个问题：一是启动日志中出现明文可用凭据；二是该账号会让部分未放行路径
 * 触发 Basic 认证挑战，与「全部接口统一走 JWT」的设计冲突。因此在此显式排除。
 * <p>
 * <b>注意</b>：{@code exclude} 只关闭「默认内存用户」这一项自动配置，
 * 并不会关闭 Spring Security 的过滤器链本身；接口的放行/拦截规则仍由认证模块的安全配置负责，
 * 排查 401/403 时不要误以为这里是总开关。
 *
 * @author solid-waste
 */
// 排除 Spring Security 的默认内存用户自动配置：本项目统一用 JWT 鉴权，
// 保留该自动配置会注册一个 user 账号并把随机密码打到启动日志，属于多余且危险的入口
@SpringBootApplication(
        scanBasePackages = "com.solidwaste",
        exclude = UserDetailsServiceAutoConfiguration.class)
@MapperScan("com.solidwaste.**.mapper")  // 递归扫描所有子模块中的 Mapper 接口
@EnableCaching  // 启用声明式缓存（配合 @Cacheable、@CacheEvict 使用）
public class SolidWasteApplication {

    /**
     * 应用程序主入口
     * <p>
     * 补充说明 —— 引导 Spring Boot 容器并在就绪后打印访问提示。
     * 执行流程：{@link SpringApplication#run(Class, String...)} 依次完成环境准备、
     * 上下文刷新（实例化全部 Bean、执行自动配置）与内嵌 Web 容器启动；
     * 该调用<b>是阻塞的</b>，方法返回即代表容器已经就绪、端口已开始监听。
     * <p>
     * 注意：容器启动失败时（端口被占用、数据源连不上、Bean 冲突、Mapper 扫描异常等），
     * {@code run} 会抛出 {@code ApplicationContextException} 等运行时异常，
     * 本方法<b>刻意不做捕获</b> —— 异常一路抛到 JVM，进程以非零退出码结束，
     * 便于 systemd / Docker 等部署脚本识别「启动失败」并触发告警或重启。
     * 若在此吞掉异常，进程会「看似活着但没有任何服务」，反而更难排查。
     * <p>
     * 注意：下方几条 {@code System.out.println} 只是给人工确认用的启动横幅，
     * 未经过日志框架（不受日志级别、日志文件、日志脱敏控制）。
     * 维护时<b>不要</b>在此打印数据源密码、JWT 密钥等敏感配置。
     *
     * @param args 命令行参数
     *             补充：可覆盖任意配置项（例如 {@code --server.port=9090}），正常启动时为空数组；
     *             本方法不解析该参数，直接透传给 Spring
     */
    public static void main(String[] args) {
        // 启动 Spring 容器：此调用阻塞直到容器就绪；抛出的异常不捕获，交给 JVM 以失败状态退出
        SpringApplication.run(SolidWasteApplication.class, args);
        // 启动成功后打印系统信息和访问地址
        // 说明：这里硬编码的 8080 与 /doc.html 仅作展示，实际端口由 application.yml 的
        // server.port 决定，改动端口时记得同步修正这两行提示，避免误导使用者
        System.out.println("========================================");
        System.out.println("  京津冀典型固废综合管理系统 启动成功！");
        System.out.println("  http://localhost:8080");
        System.out.println("  API文档: http://localhost:8080/doc.html");
        System.out.println("========================================");
    }
}
