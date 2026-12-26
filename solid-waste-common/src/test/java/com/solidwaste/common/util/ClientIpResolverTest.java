package com.solidwaste.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ClientIpResolver 单元测试 —— 锁住「限流维度不能被伪造」这条安全语义
 * <p>
 * 背景：修复前 AiController 无条件优先取 {@code X-Forwarded-For} 首段。
 * 应用只要没置于可信代理之后（或网关未剥离该头），攻击者每次换一个随机值
 * 就能拿到一个全新的限流 key，20 次/分钟的匿名 AI 限流形同虚设 ——
 * 而这里保护的是<b>真实付费的 LLM 调用</b>。
 * <p>
 * 本测试要求：默认配置下<b>任何</b>客户端可控的头都不得影响结果；
 * 只有「开关打开」<b>且</b>「对端在可信代理列表中」时才采信代理头。
 * <p>
 * 反事实验证：把 {@code trustForwardedHeaders} 默认值改成 true →
 * {@link DefaultMode#mustIgnoreSpoofedForwardedHeader} 立即失败。
 *
 * @author solid-waste
 */
@DisplayName("客户端 IP 解析 ClientIpResolver")
class ClientIpResolverTest {

    /** 构造一个对端地址为 peer、附带指定代理头的请求 */
    private MockHttpServletRequest request(String peer, String xff, String realIp) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        if (xff != null) {
            request.addHeader("X-Forwarded-For", xff);
        }
        if (realIp != null) {
            request.addHeader("X-Real-IP", realIp);
        }
        return request;
    }

    @Nested
    @DisplayName("默认模式（不信任代理头）")
    class DefaultMode {

        @Test
        @DisplayName("伪造的 X-Forwarded-For 必须被忽略，返回 TCP 对端地址")
        void mustIgnoreSpoofedForwardedHeader() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(false, "");

            // 攻击者伪造 XFF 企图换取新限流 key
            assertThat(resolver.resolve(request("203.0.113.9", "1.2.3.4", null)))
                    .isEqualTo("203.0.113.9");
            assertThat(resolver.resolve(request("203.0.113.9", "5.6.7.8", "9.9.9.9")))
                    .isEqualTo("203.0.113.9");
        }

        @Test
        @DisplayName("即使开关打开，未配置可信代理地址时仍不采信代理头（避免防护静默降级）")
        void mustNotTrustHeadersWithoutTrustedProxyList() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "");

            assertThat(resolver.resolve(request("203.0.113.9", "1.2.3.4", null)))
                    .isEqualTo("203.0.113.9");
            assertThat(resolver.isForwardedHeaderTrusted()).isFalse();
        }

        @Test
        @DisplayName("开关打开且配了地址，但请求并非来自可信代理：代理头仍被忽略")
        void mustNotTrustHeadersFromUntrustedPeer() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            // 对端不是 10.0.0.5 —— 它自称的 XFF 不可信
            assertThat(resolver.resolve(request("203.0.113.9", "1.2.3.4", null)))
                    .isEqualTo("203.0.113.9");
        }

        @Test
        @DisplayName("对端地址为空白时回退为 unknown（不能让 null 拼进 Redis key）")
        void mustFallbackWhenPeerMissing() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(false, "");

            assertThat(resolver.resolve(request(null, "1.2.3.4", null))).isEqualTo("unknown");
            assertThat(resolver.resolve(request("   ", "1.2.3.4", null))).isEqualTo("unknown");
        }

        @Test
        @DisplayName("返回值永不为 null 且不含空白（它会被直接拼进限流 key）")
        void resultMustAlwaysBeUsableAsKey() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(false, "");

            for (String peer : new String[]{null, "", "  ", "10.0.0.1"}) {
                String ip = resolver.resolve(request(peer, " 1.2.3.4 , 5.6.7.8 ", "  9.9.9.9 "));
                assertThat(ip).isNotNull().isNotBlank();
                assertThat(ip.trim()).isEqualTo(ip);
            }
        }
    }

    @Nested
    @DisplayName("可信代理模式（开关打开 + 对端在白名单中）")
    class TrustedProxyMode {

        @Test
        @DisplayName("取 X-Forwarded-For 的第一段，而不是最后一段")
        void mustTakeFirstSegmentOfXff() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            // "client, proxy1, proxy2" —— 第一段才是原始客户端
            assertThat(resolver.resolve(request("10.0.0.5", "203.0.113.7, 10.0.0.6, 10.0.0.7", null)))
                    .isEqualTo("203.0.113.7");
        }

        @Test
        @DisplayName("XFF 缺失时回退到 X-Real-IP")
        void mustFallbackToRealIp() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            assertThat(resolver.resolve(request("10.0.0.5", null, "203.0.113.8")))
                    .isEqualTo("203.0.113.8");
        }

        @Test
        @DisplayName("XFF 为空白时同样回退到 X-Real-IP")
        void mustFallbackWhenXffBlank() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            assertThat(resolver.resolve(request("10.0.0.5", "   ", "203.0.113.8")))
                    .isEqualTo("203.0.113.8");
        }

        @Test
        @DisplayName("两个头都没有时回退到对端地址")
        void mustFallbackToPeerWhenNoHeaders() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            assertThat(resolver.resolve(request("10.0.0.5", null, null))).isEqualTo("10.0.0.5");
        }

        @Test
        @DisplayName("可信代理列表支持多个地址，且忽略空白项")
        void mustSupportMultipleTrustedProxies() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, " 10.0.0.5 , ,127.0.0.1 ");

            assertThat(resolver.trustedProxyEntries()).containsExactly("10.0.0.5", "127.0.0.1");
            assertThat(resolver.resolve(request("127.0.0.1", "203.0.113.7", null)))
                    .isEqualTo("203.0.113.7");
            assertThat(resolver.resolve(request("10.0.0.5", "203.0.113.8", null)))
                    .isEqualTo("203.0.113.8");
            assertThat(resolver.isForwardedHeaderTrusted()).isTrue();
        }

        @Test
        @DisplayName("取值必须去除首尾空白（网关可能带空格）")
        void mustTrimResolvedValue() {
            ClientIpResolver resolver = new ClientIpResolver();
            resolver.configure(true, "10.0.0.5");

            assertThat(resolver.resolve(request("10.0.0.5", "  203.0.113.7  ", null)))
                    .isEqualTo("203.0.113.7");
            assertThat(resolver.resolve(request("10.0.0.5", null, "  203.0.113.8  ")))
                    .isEqualTo("203.0.113.8");
        }
    }
}
