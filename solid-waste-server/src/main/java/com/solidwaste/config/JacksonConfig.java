package com.solidwaste.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Jackson 序列化配置 —— 统一 JSON 序列化规则
 * <p>
 * 主要配置：
 * <ul>
 *   <li>LocalDateTime 类型统一序列化为 {@code yyyy-MM-dd HH:mm:ss} 格式</li>
 *   <li>避免默认的 ISO-8601 数组格式 {@code [2026,8,4,15,30,0]}，提高前端可读性</li>
 * </ul>
 * <p>
 * 注：此配置仅影响响应序列化（Java -> JSON），不影响请求反序列化。
 * 如需统一请求中的日期格式，需额外配置 {@code @DateTimeFormat} 或全局反序列化器。
 *
 * @author solid-waste
 */
@Configuration
public class JacksonConfig {

    /**
     * 全局日期时间格式化器
     */
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 自定义 ObjectMapper —— 注册 Java 8 时间模块并统一日期格式
     * <p>
     * {@link JavaTimeModule} 用于支持 Java 8 时间 API（LocalDate、LocalDateTime 等）的序列化和反序列化。
     * 通过注册自定义的 {@link LocalDateTimeSerializer}，将所有 LocalDateTime 字段序列化为统一格式。
     *
     * @param builder Spring Boot 自动配置的 Jackson2ObjectMapperBuilder
     * @return 配置好的 ObjectMapper 实例
     */
    @Bean
    public ObjectMapper objectMapper(Jackson2ObjectMapperBuilder builder) {
        JavaTimeModule module = new JavaTimeModule();
        // 注册 LocalDateTime 的自定义序列化器，统一输出格式
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME_FORMATTER));
        return builder.modules(module).build();
    }
}
