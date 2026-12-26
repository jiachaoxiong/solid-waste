package com.solidwaste.common.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;

/**
 * 客户端真实 IP 解析器 —— 限流维度的唯一可信来源
 * <p>
 * <b>为什么需要它</b>：限流按 IP 计数，而「客户端 IP」在有反向代理时并不等于 TCP 对端地址。
 * 业界通行做法是读 {@code X-Forwarded-For}，但这要求<b>应用部署在可信代理之后</b>，
 * 且代理负责剥离客户端自带的同名头。修复前的实现<b>无条件</b>信任该头：
 * 应用一旦直接对外暴露（未过网关、或网关未剥头），攻击者每次换一个随机
 * {@code X-Forwarded-For} 就能得到一个全新的限流 key —— 限流形同虚设，
 * 而本项目限流保护的是<b>真实付费的 LLM 调用</b>，等于开放了无限免费额度。
 * <p>
 * <b>本类的规则</b>：
 * <ol>
 *   <li>仅当配置 {@code app.security.trust-forwarded-headers=true} 时才读取代理头；
 *       该开关必须与「应用确实在可信代理之后」这一部署事实一致；</li>
 *   <li>打开开关后，仍只接受 {@code app.security.trusted-proxies} 中列出的对端地址
 *       转发来的代理头 —— 直连来源即使伪造了 {@code X-Forwarded-For} 也不会被采信；</li>
 *   <li>两者都不满足时一律回退 {@code getRemoteAddr()}（TCP 对端地址，客户端无法伪造）。</li>
 * </ol>
 * <p>
 * <b>默认安全（fail-safe）</b>：默认配置是「不信任任何代理头」。这样即使部署时忘了配网关，
 * 行为也是「限流按真实对端生效」而不是「限流可被任意伪造绕过」—— 宁可限流偏严，
 * 也不能让防护失效。
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>本类返回的字符串会被直接拼进 Redis key，因此<b>必须非 null 且不含空白</b>；
 *       对端地址异常时回退为字面量 {@code "unknown"}，让这类请求共用一个计数键
 *       （比让它们各自拿到无限配额更安全）。</li>
 *   <li>{@code X-Forwarded-For} 形如 {@code "client, proxy1, proxy2"}，<b>第一段</b>才是原始客户端；
 *       多层代理下逐段追加，因此不能取最后一段。</li>
 *   <li>取到的值<b>不校验 IP 格式</b>：伪造值同样只是「一个 key」，无法借此获得任何权限，
 *       唯一的风险是「换 key 绕过限流」，而这正是本类用可信代理校验堵住的。</li>
 *   <li>可信代理列表按「对端地址字符串」精确匹配，不做 CIDR 计算 ——
 *       网关与应用的部署形态通常是固定的少数几个地址，精确匹配足够且更不容易配错。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Component
public class ClientIpResolver {

    /**
     * 是否信任反向代理转发的客户端 IP 头
     * <p>
     * <b>仅在应用确实部署在可信反向代理（nginx / ALB / API 网关）之后时才应设为 true</b>，
     * 且该代理必须剥离客户端自带的 {@code X-Forwarded-For} / {@code X-Real-IP}。
     * 默认 false：直连部署下不信任任何客户端可控的头。
     */
    @Value("${app.security.trust-forwarded-headers:false}")
    private boolean trustForwardedHeaders;

    /**
     * 可信代理的对端地址列表（逗号分隔）
     * <p>
     * 只有当请求的 {@code getRemoteAddr()} 命中此列表时，其附带的代理头才会被采信。
     * 为空表示「即使打开了信任开关，也不接受任何代理头」—— 双重保险，
     * 避免只开了开关却忘了填地址时防护静默降级。
     * <p>
     * 典型取值：{@code 127.0.0.1}（同机 nginx）、{@code 10.0.0.5}（内网网关）。
     * 注意 Docker bridge 网络下应用看到的可能是网关 IP（如 {@code 172.18.0.1}）而非宿主机地址，
     * 配置时以容器内 {@code request.getRemoteAddr()} 的实际值为准。
     */
    @Value("${app.security.trusted-proxies:}")
    private String trustedProxies;

    /**
     * 解析客户端真实 IP
     * <p>
     * 依次尝试：可信代理转发的 {@code X-Forwarded-For} 首段 → 可信代理转发的
     * {@code X-Real-IP} → TCP 对端地址。
     * <p>
     * <b>注意</b>：前两步都要求「开关打开」<b>且</b>「对端在可信代理列表中」，
     * 两个条件缺一不可；任一不满足直接走对端地址，绝不读取客户端可控的头。
     *
     * @param request HTTP 请求，不可为 null（由 Spring MVC 注入）
     * @return 用于限流维度的客户端标识，恒为非 null、非空白字符串
     */
    public String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        // 对端地址本身异常时不能让 null 流进 key 拼接（会得到字面量 "null"，语义模糊）
        String peer = StringUtils.hasText(remoteAddr) ? remoteAddr.trim() : "unknown";

        // 双重条件：开关打开 + 对端确实是可信代理。直连来源永远走 peer，伪造头无效。
        if (!trustForwardedHeaders || !isTrustedProxy(peer)) {
            return peer;
        }

        // XFF 首段是原始客户端；多层代理下逐段追加，取第一段而不是最后一段
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            String first = forwarded.split(",")[0].trim();
            if (StringUtils.hasText(first)) {
                return first;
            }
        }

        // 部分网关只设置 X-Real-IP 而不设置 XFF，作为第二优先级兜底
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }

        // 代理可信但没附带任何客户端 IP 头：退化为对端地址
        return peer;
    }

    /**
     * 判断对端地址是否在可信代理列表中
     * <p>
     * 精确字符串匹配（不做 CIDR 计算）。列表为空时返回 false ——
     * 即「打开了信任开关但没配地址」时仍不采信代理头，避免防护静默降级。
     *
     * @param peer 对端地址（已 trim）
     * @return true-该对端是可信代理，其转发的客户端 IP 头可被采信
     */
    private boolean isTrustedProxy(String peer) {
        if (!StringUtils.hasText(trustedProxies)) {
            return false;
        }
        return Arrays.stream(trustedProxies.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .anyMatch(entry -> entry.equals(peer));
    }

    /**
     * 供测试与配置自检使用：当前是否处于「信任代理头」模式
     * <p>
     * 仅当开关打开<b>且</b>至少配了一个可信代理地址时才返回 true ——
     * 只有开关没有地址时仍视为不信任（见 {@link #isTrustedProxy} 的说明）。
     *
     * @return true-代理头会被采信
     */
    public boolean isForwardedHeaderTrusted() {
        return trustForwardedHeaders && StringUtils.hasText(trustedProxies);
    }

    /**
     * 供测试使用：注入配置（避免为了一次解析加载整个 Spring 上下文）
     *
     * @param trustForwardedHeaders 是否信任代理头
     * @param trustedProxies        可信代理地址列表，逗号分隔
     */
    void configure(boolean trustForwardedHeaders, String trustedProxies) {
        this.trustForwardedHeaders = trustForwardedHeaders;
        this.trustedProxies = trustedProxies;
    }

    /**
     * 供测试使用：当前可信代理列表（已拆分、去空白）
     *
     * @return 可信代理地址列表，永不为 null
     */
    List<String> trustedProxyEntries() {
        if (!StringUtils.hasText(trustedProxies)) {
            return List.of();
        }
        return Arrays.stream(trustedProxies.split(","))
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .toList();
    }
}
