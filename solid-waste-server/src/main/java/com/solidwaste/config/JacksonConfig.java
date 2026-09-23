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
 * <p>
 * <b>关键设计与约定</b>：
 * <ul>
 *   <li><b>为何要自定义 ObjectMapper，而不能只靠 application.yml</b>：本类返回的
 *       {@code ObjectMapper} Bean 会<b>替换</b> Spring Boot 自动配置的默认实例，
 *       因此同时影响 {@code @ResponseBody} 的 JSON 输出、{@code RestTemplate} 的编解码，
 *       以及任何显式注入 {@code ObjectMapper} 的业务代码 —— 全局只有一套时间格式，避免各模块各写各的。</li>
 *   <li><b>基于 builder 扩展，而不是直接 {@code new ObjectMapper()}</b>：通过入参的
 *       {@link Jackson2ObjectMapperBuilder} 构建，可以继承 Spring Boot 已装配好的特性开关
 *       （日期格式、属性包含策略、命名策略等），因而优于自行 {@code new ObjectMapper()}。
 *       <b>但要注意</b>：本类末行调用的 {@code builder.modules(module)} 会<b>替换</b>整个模块列表
 *       并关闭模块自动探测，反而会丢掉 Boot 注入的 {@code ParameterNamesModule} ——
 *       具体见 {@link #objectMapper(Jackson2ObjectMapperBuilder)} 中的说明。</li>
 *   <li><b>只覆盖序列化方向</b>：此处注册的是 {@link LocalDateTimeSerializer}（Java → JSON）。
 *       请求体中的日期时间仍按 Jackson 默认规则解析，前端若传 {@code "2026-08-04 15:30:00"}
 *       这类非 ISO-8601 字符串，可能反序列化失败。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本类只给 {@code LocalDateTime} 指定了序列化器；
 * {@code LocalDate}、{@code LocalTime} 仍沿用 {@link JavaTimeModule} 的默认格式（ISO-8601，
 * 如 {@code 2026-08-04}）。若要统一，必须在此继续追加相应的 Serializer，只改常量是不够的。
 * <p>
 * <b>注意</b>：本配置<b>不涉及</b> Long 型主键的精度问题。前端 JS 的 Number 无法精确表示
 * 超过 2^53 的整数，若后续主键使用雪花算法（19 位），需要另行配置 Long → String 序列化，
 * 否则前端会出现 ID 末位被抹平、查不到数据的现象。
 *
 * @author solid-waste
 */
@Configuration
public class JacksonConfig {

    /**
     * 全局日期时间格式化器
     * <p>
     * 必须是<b>线程安全</b>的：{@link DateTimeFormatter} 本身不可变、可安全共享，
     * 因此声明为 {@code static final} 常量，避免每次序列化都重新 {@code ofPattern}（该操作开销不小）。
     * <p>
     * 模式串用 {@code HH}（24 小时制）而非 {@code hh}（12 小时制），
     * 否则下午的时间会缺少 AM/PM 标记而产生歧义。
     */
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 自定义 ObjectMapper —— 注册 Java 8 时间模块并统一日期格式
     * <p>
     * {@link JavaTimeModule} 用于支持 Java 8 时间 API（LocalDate、LocalDateTime 等）的序列化和反序列化。
     * 通过注册自定义的 {@link LocalDateTimeSerializer}，将所有 LocalDateTime 字段序列化为统一格式。
     *
     * <p>
     * 生命周期：返回的 {@code ObjectMapper} 是 Spring 单例、全局唯一且常驻；
     * Jackson 的 ObjectMapper 在<b>配置完成后</b>是线程安全的，可以放心共享。
     * 但请勿在业务代码中再对它调用 {@code configure(...)} / {@code registerModule(...)}，
     * 那会污染整个应用的序列化行为（这类问题往往只在并发下偶发，极难排查）。
     * <p>
     * <b>注意（{@code modules(...)} 的隐蔽副作用，容易埋雷）</b>：在 Spring 中
     * {@code builder.modules(module)} <b>不是</b>「追加」语义，而是用传入的模块
     * <b>整体替换</b>已有模块列表，并把 {@code findModulesViaServiceLoader} 与
     * {@code findWellKnownModules} 一并置为 {@code false}（见 {@code Jackson2ObjectMapperBuilder#modules}）。
     * <p>
     * 而 Spring Boot 恰恰是通过 {@code builder.modulesToInstall(...)} 把容器中的
     * {@code Module} Bean 追加进这个列表的，这些 Bean 中包含 Boot 为支持
     * 「按构造器参数名反序列化」而注册的 {@code ParameterNamesModule}。
     * 因此本方法最后一行会<b>静默丢弃</b>这些模块，同时关闭模块自动探测。
     * <p>
     * 对本项目的实际影响：
     * <ul>
     *   <li><b>JSR-310 不受影响</b>：{@code JavaTimeModule} 已在此显式注册，
     *       它本身即覆盖 LocalDate / LocalDateTime / LocalTime，日期序列化照常工作；</li>
     *   <li><b>{@code ParameterNamesModule} 失效</b>：一旦出现「依赖构造器参数名反序列化」的场景
     *       （Java record、无默认构造器的不可变 DTO、仅标 {@code @JsonCreator} 而未写
     *       {@code @JsonProperty} 的类），就会报
     *       「Cannot construct instance ... no Creators, like default constructor, exist」。
     *       现有 DTO 多为 Lombok {@code @Data}（默认构造器 + setter），所以尚未暴露。</li>
     * </ul>
     * <p>
     * <b>后续若新增 record / 不可变 DTO</b>，应把该行改为「追加式」写法，
     * 以保留 Boot 已装的模块并恢复自动探测：
     * <pre>
     * builder.modulesToInstall(modules -&gt; modules.add(module)).build();
     * </pre>
     * 而不要继续使用会整体替换的 {@code modules(...)}。
     * <p>
     * 注意：本方法只添加了序列化器，因此反序列化（JSON → LocalDateTime）仍走默认规则；
     * 若前端提交的日期格式与输出格式不一致，会出现「能查不能改」的现象。
     *
     * @param builder Spring Boot 自动配置的 Jackson2ObjectMapperBuilder
     * @return 配置好的 ObjectMapper 实例
     */
    @Bean
    public ObjectMapper objectMapper(Jackson2ObjectMapperBuilder builder) {
        // 新建 Java 8 时间模块：封装 LocalDateTime 这类 JSR-310 类型的处理器
        JavaTimeModule module = new JavaTimeModule();
        // 注册 LocalDateTime 的自定义序列化器，统一输出格式
        // 只覆盖序列化方向，解析（反序列化）行为保持不变
        module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME_FORMATTER));
        // 交给 builder 构建。
        // 注意：modules(...) 是「替换」而非「追加」——它会丢弃 Spring Boot 通过
        // modulesToInstall 注入的 Module Bean（含 ParameterNamesModule）并关闭模块自动探测；
        // 详见方法上方的说明。此处保持原写法是为了不改动既有行为。
        return builder.modules(module).build();
    }
}
