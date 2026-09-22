package com.solidwaste.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 登录频率限制器 —— 基于 Redis 的分布式限流。
 * <p>
 * 规则：同一用户名在 5 分钟内失败满 5 次，锁定 15 分钟；登录成功立即清除计数。
 * <p>
 * <b>为什么从进程内 Map 迁到 Redis</b>：原实现使用 {@code ConcurrentHashMap}，有两个问题：
 * <ol>
 *   <li>多实例部署时各实例计数互相独立，攻击者轮询实例即可绕过限流；</li>
 *   <li>条目只有在 {@code isLocked} / {@code clearAttempts} 被调用时才清理，
 *       攻击者用海量随机用户名调用 {@code recordFailure} 会让 Map 无限增长（内存 DoS）。</li>
 * </ol>
 * 迁移后计数天然跨实例共享，并由 Redis TTL 自动过期，不再需要手动淘汰。
 * <p>
 * <b>可用性取舍（fail-open）</b>：Redis 异常时限流降级为「不限制」并记录错误日志，
 * 而不是让登录整体不可用 —— 否则一次 Redis 故障会放大成全站无法登录。
 *
 * @author solid-waste
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginRateLimiter {

    /** 最大失败次数 */
    private static final int MAX_ATTEMPTS = 5;

    /** 失败计数窗口 */
    private static final Duration WINDOW = Duration.ofMinutes(5);

    /** 锁定时长 */
    private static final Duration LOCK = Duration.ofMinutes(15);

    /** 失败计数 key 前缀 */
    private static final String FAIL_KEY_PREFIX = "login:fail:";

    /** 锁定标记 key 前缀 */
    private static final String LOCK_KEY_PREFIX = "login:lock:";

    private final StringRedisTemplate redisTemplate;

    /**
     * 检查是否被锁定
     *
     * @param key 用户名或 IP
     * @return 剩余锁定秒数（0 表示未锁定）
     */
    public long isLocked(String key) {
        try {
            Long ttl = redisTemplate.getExpire(lockKey(key), TimeUnit.SECONDS);
            return (ttl != null && ttl > 0) ? ttl : 0L;
        } catch (Exception e) {
            log.error("登录限流检查失败，本次降级为不限制: key={}", key, e);
            return 0L;
        }
    }

    /**
     * 记录一次登录失败；失败次数达到阈值时写入锁定标记
     *
     * @param key 用户名或 IP
     */
    public void recordFailure(String key) {
        try {
            String failKey = failKey(key);
            Long count = redisTemplate.opsForValue().increment(failKey);
            if (count == null) {
                return;
            }
            if (count == 1L) {
                // 仅在首次失败时设置窗口 TTL，保证窗口从第一次失败起算
                redisTemplate.expire(failKey, WINDOW);
            }
            if (count >= MAX_ATTEMPTS) {
                redisTemplate.opsForValue().set(lockKey(key), "1", LOCK);
            }
        } catch (Exception e) {
            log.error("记录登录失败次数失败: key={}", key, e);
        }
    }

    /**
     * 登录成功后清除失败计数与锁定标记
     *
     * @param key 用户名或 IP
     */
    public void clearAttempts(String key) {
        try {
            redisTemplate.delete(List.of(failKey(key), lockKey(key)));
        } catch (Exception e) {
            log.error("清除登录失败计数失败: key={}", key, e);
        }
    }

    private String failKey(String key) {
        return FAIL_KEY_PREFIX + key;
    }

    private String lockKey(String key) {
        return LOCK_KEY_PREFIX + key;
    }
}
