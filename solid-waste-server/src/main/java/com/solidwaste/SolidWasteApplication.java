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
 * @author solid-waste
 */
@SpringBootApplication(
        scanBasePackages = "com.solidwaste",
        exclude = UserDetailsServiceAutoConfiguration.class)
@MapperScan("com.solidwaste.**.mapper")  // 递归扫描所有子模块中的 Mapper 接口
@EnableCaching  // 启用声明式缓存（配合 @Cacheable、@CacheEvict 使用）
public class SolidWasteApplication {

    /**
     * 应用程序主入口
     *
     * @param args 命令行参数
     */
    public static void main(String[] args) {
        SpringApplication.run(SolidWasteApplication.class, args);
        // 启动成功后打印系统信息和访问地址
        System.out.println("========================================");
        System.out.println("  京津冀典型固废综合管理系统 启动成功！");
        System.out.println("  http://localhost:8080");
        System.out.println("  API文档: http://localhost:8080/doc.html");
        System.out.println("========================================");
    }
}
