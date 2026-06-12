package com.gkzy.solidwaste;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;

/**
 * 京津冀典型固废综合管理系统 —— 启动入口
 *
 * 系统分为三大板块：
 * - 前台展示板块：公开门户，访客可浏览固废信息
 * - 后台信息管理板块：固废产生企业发布和管理固废信息
 * - 后台处置板块：固废处置企业浏览固废市场，制定处置方案
 */
@SpringBootApplication(scanBasePackages = "com.gkzy.solidwaste")
@MapperScan("com.gkzy.solidwaste.**.mapper")
@EnableCaching
public class SolidWasteApplication {
    public static void main(String[] args) {
        SpringApplication.run(SolidWasteApplication.class, args);
        System.out.println("========================================");
        System.out.println("  京津冀典型固废综合管理系统 启动成功！");
        System.out.println("  http://localhost:8080");
        System.out.println("  API文档: http://localhost:8080/doc.html");
        System.out.println("========================================");
    }
}
