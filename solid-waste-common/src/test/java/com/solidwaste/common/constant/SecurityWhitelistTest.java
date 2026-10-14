package com.solidwaste.common.constant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.AntPathMatcher;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 免认证白名单的守卫测试
 * <p>
 * <b>为什么需要它</b>：{@link SecurityWhitelist#PUBLIC_PATHS} 是整个系统的鉴权总开关 ——
 * 一条写得太宽的规则（例如把 {@code /api/ai/**} 加进来）会让新的受保护接口
 * <b>静默地</b>变成匿名可访问：接口本身照常工作，日志里没有任何异常，
 * 只有"本该 401 的请求返回了 200"这一种表现，而它不会被告警发现。
 * <p>
 * 本类因此同时包含<b>正反两组断言</b>：反例（新接口不在白名单内）+ 正例（公开接口仍在白名单内）。
 * 只有正例存在，反例才是有意义的 —— 否则匹配逻辑一旦失效，所有反例都会"通过"。
 * <p>
 * 说明：这里用 {@link AntPathMatcher} 近似框架的匹配语义（Spring Security 内部的
 * {@code PathPatternRequestMatcher} 与它对本项目这些简单模式的结论一致）。
 * 本类锁定的是<b>规则集合本身</b>，不试图复刻框架的匹配实现。
 */
@DisplayName("SecurityWhitelist 免认证白名单")
class SecurityWhitelistTest {

    private final AntPathMatcher matcher = new AntPathMatcher();

    /**
     * 反例：清空对话记忆是按用户身份执行的破坏性操作，必须要求登录
     */
    @Test
    @DisplayName("清空对话记忆接口不在白名单内（必须登录）")
    void shouldRequireAuthenticationForClearChatMemory() {
        assertThat(isWhitelisted("/api/ai/chat/memory"))
                .as("清空记忆需要可信身份，绝不能免认证放行")
                .isFalse();
    }

    /**
     * 正例（对照组）：公开对话接口仍然免认证
     * <p>
     * 它同时证明了上面的反例不是因为"匹配逻辑根本没生效"而通过。
     */
    @Test
    @DisplayName("公开对话接口仍在白名单内（对照组）")
    void shouldKeepPublicChatWhitelisted() {
        assertThat(isWhitelisted("/api/public/ai/chat"))
                .as("公开门户接口必须保持免认证，否则匿名访客无法提问")
                .isTrue();
    }

    /**
     * 反例：管理端 AI 接口（知识库管理）不得免认证
     */
    @Test
    @DisplayName("AI 管理端接口不在白名单内")
    void shouldRequireAuthenticationForAdminAiApis() {
        assertThat(isWhitelisted("/api/admin/knowledge-base/1/document")).isFalse();
    }

    private boolean isWhitelisted(String path) {
        return Arrays.stream(SecurityWhitelist.PUBLIC_PATHS)
                .anyMatch(pattern -> matcher.match(pattern, path));
    }
}
