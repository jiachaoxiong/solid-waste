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
 *
 * @author solid-waste
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisRateLimiter {

    private final StringRedisTemplate redisTemplate;

    /**
     * 尝试获取一次配额
     *
     * @param key    限流维度 key，建议包含业务与维度值，例如 {@code "ai:chat:1.2.3.4"}
     * @param limit  窗口内允许的最大次数
     * @param window 窗口长度
     * @return 剩余可用次数；返回 <b>-1</b> 表示已超限
     */
    public long tryAcquire(String key, int limit, Duration window) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count == null) {
                return limit;
            }
            if (count == 1L) {
                // 仅在首次计数时设置窗口 TTL，保证窗口从第一次请求开始计算
                redisTemplate.expire(key, window);
            }
            if (count > limit) {
                return -1L;
            }
            return limit - count;
        } catch (Exception e) {
            log.error("限流检查失败，本次降级为放行: key={}", key, e);
            return limit;
        }
    }
}
