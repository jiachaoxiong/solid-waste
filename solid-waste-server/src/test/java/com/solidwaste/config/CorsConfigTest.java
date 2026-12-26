package com.solidwaste.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.CorsFilter;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CorsConfig 单元测试 —— 锁住三条生产部署必须成立的语义
 * <p>
 * 背景：修复前存在两个问题，二者都会在「前后端分域部署」时才暴露，
 * 而在开发期被 Vite 的同源代理完全掩盖：
 * <ol>
 *   <li><b>来源是编译期常量</b> —— 生产换域名必须改代码重新打包；</li>
 *   <li><b>过滤器没有 {@code @Order}</b> —— 按默认最低优先级注册，而 Spring Security
 *       过滤器链 order = -100 更早执行，于是受保护路径的 OPTIONS 预检会先被
 *       {@code anyRequest().authenticated()} 拦成 401，浏览器表现为「跨域失败」而非 403。</li>
 * </ol>
 * <p>
 * 反事实验证：把 {@code @Order} 去掉 → {@link #filterMustRunBeforeSpringSecurityChain} 失败；
 * 把 {@code allowedOrigins} 改回硬编码常量 → {@link #originsMustComeFromConfiguration} 失败。
 *
 * @author solid-waste
 */
@DisplayName("跨域配置 CorsConfig")
class CorsConfigTest {

    /** 实例化并注入配置项 —— 避免为了一次解析去加载整个 Spring 上下文 */
    private CorsConfig configWith(String origins) {
        CorsConfig config = new CorsConfig();
        ReflectionTestUtils.setField(config, "allowedOrigins", origins);
        return config;
    }

    @SuppressWarnings("unchecked")
    private CorsConfiguration corsConfigurationOf(CorsFilter filter) {
        // CorsFilter 内部的 configSource 是 private 字段；取出来才能断言真正生效的规则。
        // UrlBasedCorsConfigurationSource 内部按路径存了一份 Map，直接读它比走 getCorsConfiguration(request) 简单。
        Object source = ReflectionTestUtils.getField(filter, "configSource");
        assertThat(source).as("CorsFilter 应持有 configSource").isNotNull();
        Object corsConfigurations = ReflectionTestUtils.getField(source, "corsConfigurations");
        assertThat(corsConfigurations).isInstanceOf(java.util.Map.class);

        Map<String, CorsConfiguration> byPath = (Map<String, CorsConfiguration>) corsConfigurations;
        assertThat(byPath)
                .as("CORS 只应注册在 /api/** 上，不应无差别开放给所有路径")
                .hasSize(1);
        // 内部 Map 的 key 可能是规范化后的路径（如去掉 /** 或补上前导斜杠），因此不硬断言字面量
        return byPath.values().iterator().next();
    }

    @Test
    @DisplayName("过滤器必须抢在 Spring Security 链之前执行（否则预检会被 401 拦掉）")
    void filterMustRunBeforeSpringSecurityChain() throws NoSuchMethodException {
        Method method = CorsConfig.class.getMethod("corsFilter");
        Order order = method.getAnnotation(Order.class);

        assertThat(order)
                .as("corsFilter 必须标注 @Order，否则按最低优先级注册，会晚于 Spring Security 链（order=-100）")
                .isNotNull();
        assertThat(order.value())
                .as("order 必须 <= Spring Security 过滤器链的 -100")
                .isLessThanOrEqualTo(-100);
        assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    @Test
    @DisplayName("来源必须来自配置，而不是编译期常量（生产换域名不应改代码）")
    void originsMustComeFromConfiguration() {
        CorsConfiguration cors = corsConfigurationOf(
                configWith("https://sw.example.com, https://admin.sw.example.com").corsFilter());

        assertThat(cors.getAllowedOrigins())
                .containsExactly("https://sw.example.com", "https://admin.sw.example.com");
    }

    @Test
    @DisplayName("来源配置为空时得到空列表：宁可跨域失败，也不放行意料之外的来源")
    void blankOriginsMustNotAllowAnything() {
        assertThat(corsConfigurationOf(configWith("").corsFilter()).getAllowedOrigins()).isEmpty();
        assertThat(corsConfigurationOf(configWith("   ").corsFilter()).getAllowedOrigins()).isEmpty();
        assertThat(corsConfigurationOf(configWith(null).corsFilter()).getAllowedOrigins()).isEmpty();
    }

    @Test
    @DisplayName("来源解析要去空白、丢空项（手写环境变量常带空格与尾逗号）")
    void originsMustBeTrimmedAndBlankItemsDropped() {
        CorsConfiguration cors = corsConfigurationOf(
                configWith(" https://a.com , ,https://b.com, ").corsFilter());

        assertThat(cors.getAllowedOrigins()).containsExactly("https://a.com", "https://b.com");
    }

    @Test
    @DisplayName("方法与请求头必须收敛，不能是 \"*\"（减小攻击面）")
    void methodsAndHeadersMustNotBeWildcard() {
        CorsConfiguration cors = corsConfigurationOf(configWith("https://a.com").corsFilter());

        assertThat(cors.getAllowedMethods())
                .as("方法收敛为实际用到的集合，且必须保留 OPTIONS（浏览器预检）")
                .containsExactlyInAnyOrderElementsOf(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        assertThat(cors.getAllowedHeaders())
                .as("请求头收敛为必要项：新增自定义头时必须同步这里")
                .containsExactlyInAnyOrderElementsOf(List.of("Authorization", "Content-Type", "X-Requested-With"));
        assertThat(cors.getAllowedMethods()).doesNotContain("*");
        assertThat(cors.getAllowedHeaders()).doesNotContain("*");
    }

    @Test
    @DisplayName("凭据与来源通配互斥：allowCredentials=true 时来源绝不能是 *")
    void credentialsMustNotPairWithWildcardOrigin() {
        CorsConfiguration cors = corsConfigurationOf(configWith("https://a.com").corsFilter());

        assertThat(cors.getAllowCredentials()).isTrue();
        assertThat(cors.getAllowedOrigins())
                .as("浏览器规范：携带凭据的响应不允许通配来源，两者互斥")
                .doesNotContain("*");
        assertThat(cors.getExposedHeaders()).contains("Authorization");
    }
}
