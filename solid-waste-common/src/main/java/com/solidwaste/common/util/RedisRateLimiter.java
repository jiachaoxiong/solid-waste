package com.solidwaste.common.util;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 基于 Redis 的固定窗口限流器 —— 供各业务按需组合限流维度（P1-14 等）。
 * <p>
 * 窗口从**首次请求**开始计时：计数 key 第一次写入时设置 TTL，到期自动清零，
 * 因此不需要额外的清理任务，也不会像进程内 Map 那样无限增长。
 * <p>
 * <b>可用性取舍（fail-open）</b>：Redis 异常时降级为「放行」并记录错误日志，
 * 避免一次 Redis 故障导致所有受限接口不可用。这与 {@code LoginRateLimiter} 的取舍保持一致。
 * <p>
 * <b>算法局限（选择固定窗口的原因与代价）</b>
 * <ul>
 *   <li>固定窗口存在<b>临界突刺</b>问题：若窗口为 1 分钟、上限 10 次，客户端在第 59 秒打 10 次、
 *       第 61 秒再打 10 次，两秒内实际通过了 20 次。用于防刷够用，但不适合需要严格匀速的场景
 *       （那种场景应换用令牌桶或滑动窗口）。</li>
 *   <li>计数与设置 TTL 是<b>两次独立的 Redis 调用</b>，不是原子操作。若在两者之间进程崩溃/网络中断，
 *       key 会一直留存在 Redis 中永不过期。<b>这是已知取舍，不要据此认为限流是精确的。</b></li>
 *   <li>INCR + EXPIRE 的组合在多实例部署下天然共享计数（都读同一个 key），
 *       因此本限流器是<b>集群维度</b>的，而不是单机维度。</li>
 * </ul>
 * <p>
 * <b>Bean 装配</b>：构造器由 Lombok {@code @RequiredArgsConstructor} 生成，
 * 自动注入唯一的 final 字段 {@code redisTemplate}；作为单例 Bean 被各业务组合使用，
 * 自身<b>不保存任何限流状态</b>（状态全部在 Redis 侧），因此可安全并发调用。
 *
 * @author solid-waste
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisRateLimiter {

    /**
     * Redis 字符串模板 —— 由 Spring 注入的单例 Bean，内部为线程安全的连接工厂，可并发使用
     */
    private final StringRedisTemplate redisTemplate;

    /**
     * 尝试获取一次配额
     * <p>
     * <b>返回值语义</b>：返回 {@code >= 0} 表示本次已放行，数值是<b>剩余可用次数</b>
     * （可为 0，表示本次是最后一名额）；返回 {@code -1} 表示已超限，调用方应拒绝请求
     * （通常抛 {@link com.solidwaste.common.RateLimitExceededException}）。
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>本方法<b>不会抛异常</b>：Redis 不可用时降级放行并返回 {@code limit}
     *       （即"配额满满"的乐观值），因此调用方不能通过返回值判断 Redis 是否健康。</li>
     *   <li>「先自增后判断」意味着<b>被拒绝的请求也会消耗计数</b>，窗口内的计数只会增大，
     *       不会由于被拒而延长或重置，这是否符合预期取决于调用方，无需额外处理。</li>
     *   <li>key 设计必须包含可区分维度（如 IP、userId），否则不同用户会互相挤占配额；
     *       同时应避免构造超长 key。</li>
     *   <li>{@code window} 只在 key 首次创建时生效，后续同 key 调用<b>不会</b>续期或改窗口；
     *       若同一 key 先后用不同 window 调用，以首次为准。</li>
     * </ul>
     *
     * @param key    限流维度 key，建议包含业务与维度值，例如 {@code "ai:chat:1.2.3.4"}，不可为 null
     * @param limit  窗口内允许的最大次数，应大于 0；传入非正数时所有请求都会被判超限
     * @param window 窗口长度，必须为正；为 0 或负值会让 key 立即过期，限流形同失效
     * @return 剩余可用次数（0 ~ limit）；返回 <b>-1</b> 表示已超限；Redis 异常时返回 limit（放行）
     */
    public long tryAcquire(String key, int limit, Duration window) {
        try {
            // INCR：原子自增并返回自增后的值，天然并发安全，多个实例共享同一计数
            Long count = redisTemplate.opsForValue().increment(key);
            // count 为 null 属于异常返回值（如 pipeline/事务模式），此时无法判断配额，按放行处理
            if (count == null) {
                return limit;
            }
            if (count == 1L) {
                // 仅在首次计数时设置窗口 TTL，保证窗口从第一次请求开始计算
                // 后续请求不再续期，否则持续访问会让计数永不归零，等同于永久封禁
                redisTemplate.expire(key, window);
            }
            if (count > limit) {
                // 超出配额：返回 -1 作为统一的"拒绝"哨兵值，与"剩余 0 次"区分开
                return -1L;
            }
            return limit - count;
        } catch (Exception e) {
            // fail-open：Redis 故障不应升级为业务不可用，记录错误日志后放行
            // 注意此处捕获 Exception 而非更具体的异常，是为了覆盖序列化、连接、超时等所有情况
            log.error("限流检查失败，本次降级为放行: key={}", key, e);
            return limit;
        }
    }
}
