package com.gkzy.solidwaste.ai.config;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * AI 模块配置 —— 扫描 AI 模块的所有 Bean
 */
@Configuration
@ComponentScan(basePackages = "com.gkzy.solidwaste.ai")
public class AiConfig {
}
