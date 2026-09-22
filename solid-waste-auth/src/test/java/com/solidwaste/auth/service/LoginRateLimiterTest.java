package com.solidwaste.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 登录频率限制器单元测试（Redis 实现）。
 * <p>
 * 用内存 Map 模拟 Redis 的计数与过期语义，从而在不依赖真实 Redis 的前提下
 * 验证限流规则本身；同时覆盖 Redis 故障时的降级行为。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("登录频率限制器 LoginRateLimiter 单元测试（Redis 实现）")
class LoginRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private LoginRateLimiter rateLimiter;

    /** 模拟 Redis 计数器 */
    private final Map<String, Long> counters = new HashMap<>();

    /** 模拟 Redis 过期时间（毫秒时间戳） */
    private final Map<String, Long> expirations = new HashMap<>();

    @BeforeEach
    void setUp() {
        counters.clear();
        expirations.clear();

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        // INCR 语义
        lenient().when(valueOperations.increment(anyString())).thenAnswer(inv -> {
            String k = inv.getArgument(0);
            return counters.merge(k, 1L, Long::sum);
        });

        // EXPIRE key <duration>
        lenient().when(redisTemplate.expire(anyString(), any(Duration.class))).thenAnswer(inv -> {
            String k = inv.getArgument(0);
            Duration d = inv.getArgument(1);
            expirations.put(k, System.currentTimeMillis() + d.toMillis());
            return true;
        });

        // SET key value EX <duration>（ValueOperations#set 返回 void，须用 doAnswer 打桩）
        lenient().doAnswer(inv -> {
            String k = inv.getArgument(0);
            Duration d = inv.getArgument(2);
            expirations.put(k, System.currentTimeMillis() + d.toMillis());
            return null;
        }).when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        // TTL 语义：不存在返回 -2，存在则返回剩余秒数
        lenient().when(redisTemplate.getExpire(anyString(), any(TimeUnit.class))).thenAnswer(inv -> {
            String k = inv.getArgument(0);
            Long exp = expirations.get(k);
            if (exp == null) {
                return -2L;
            }
            long remainMs = exp - System.currentTimeMillis();
            return remainMs > 0 ? remainMs / 1000 : -2L;
        });

        // DEL 语义
        lenient().when(redisTemplate.delete(anyCollection())).thenAnswer(inv -> {
            Collection<String> keys = inv.getArgument(0);
            keys.forEach(k -> {
                counters.remove(k);
                expirations.remove(k);
            });
            return (long) keys.size();
        });

        rateLimiter = new LoginRateLimiter(redisTemplate);
    }

    @Nested
    @DisplayName("isLocked 锁定检查")
    class IsLockedTests {

        @Test
        @DisplayName("新 key 初始状态应为未锁定（返回 0）")
        void isLocked_NewKey_ShouldReturnZero() {
            assertThat(rateLimiter.isLocked("newUser")).isZero();
        }

        @Test
        @DisplayName("失败次数未达到阈值时不应锁定")
        void isLocked_BelowThreshold_ShouldReturnZero() {
            String key = "testUser";
            for (int i = 0; i < 4; i++) {
                rateLimiter.recordFailure(key);
            }

            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("失败次数达到阈值（5次）后应被锁定，且剩余时间不超过 900 秒")
        void isLocked_AtThreshold_ShouldLock() {
            String key = "testUser";
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }

            long remaining = rateLimiter.isLocked(key);
            assertThat(remaining).isPositive().isLessThanOrEqualTo(900);
        }
    }

    @Nested
    @DisplayName("recordFailure 记录失败")
    class RecordFailureTests {

        @Test
        @DisplayName("记录一次失败后不应被锁定（未到阈值）")
        void recordFailure_ShouldNotLockBelowThreshold() {
            String key = "user1";
            rateLimiter.recordFailure(key);

            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("首次失败应为计数 key 设置窗口 TTL（5 分钟）")
        void recordFailure_FirstTime_ShouldSetWindowTtl() {
            rateLimiter.recordFailure("user1");

            // 计数 key 存在过期时间，说明窗口已开始计时
            assertThat(expirations).containsKey("login:fail:user1");
            long ttlMs = expirations.get("login:fail:user1") - System.currentTimeMillis();
            assertThat(ttlMs).isPositive().isLessThanOrEqualTo(Duration.ofMinutes(5).toMillis());
        }

        @Test
        @DisplayName("连续记录 5 次失败后应被锁定")
        void recordFailure_FiveTimes_ShouldLock() {
            String key = "user1";
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }

            assertThat(rateLimiter.isLocked(key)).isPositive();
        }

        @Test
        @DisplayName("超过阈值后继续记录失败应保持锁定状态")
        void recordFailure_BeyondThreshold_ShouldStayLocked() {
            String key = "user1";
            for (int i = 0; i < 10; i++) {
                rateLimiter.recordFailure(key);
            }

            assertThat(rateLimiter.isLocked(key)).isPositive();
        }
    }

    @Nested
    @DisplayName("clearAttempts 清除计数")
    class ClearAttemptsTests {

        @Test
        @DisplayName("清除后 isLocked 应返回 0")
        void clearAttempts_ShouldResetLockStatus() {
            String key = "user1";
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }
            assertThat(rateLimiter.isLocked(key)).isPositive();

            rateLimiter.clearAttempts(key);

            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("清除后重新记录失败应从 0 开始计数")
        void clearAttempts_ThenRecord_ShouldStartFresh() {
            String key = "user1";
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }
            rateLimiter.clearAttempts(key);

            rateLimiter.recordFailure(key);

            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("清除不存在的 key 不应抛异常")
        void clearAttempts_NonExistentKey_ShouldNotThrow() {
            rateLimiter.clearAttempts("nonExistent");
        }
    }

    @Nested
    @DisplayName("独立 key 隔离性")
    class KeyIsolationTests {

        @Test
        @DisplayName("不同 key 的失败计数应相互独立")
        void differentKeys_ShouldBeIsolated() {
            String key1 = "userA";
            String key2 = "userB";

            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key1);
            }
            rateLimiter.recordFailure(key2);
            rateLimiter.recordFailure(key2);

            assertThat(rateLimiter.isLocked(key1)).isPositive();
            assertThat(rateLimiter.isLocked(key2)).isZero();
        }
    }

    @Nested
    @DisplayName("Redis 故障降级（fail-open）")
    class RedisFailureTests {

        @Test
        @DisplayName("Redis 异常时 isLocked 降级为不限制，不抛异常")
        void isLocked_WhenRedisDown_ShouldFailOpen() {
            when(redisTemplate.getExpire(anyString(), any(TimeUnit.class)))
                    .thenThrow(new RuntimeException("connection refused"));

            assertThat(rateLimiter.isLocked("anyUser")).isZero();
        }

        @Test
        @DisplayName("Redis 异常时 recordFailure 不抛异常（避免登录接口 500）")
        void recordFailure_WhenRedisDown_ShouldNotThrow() {
            when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("connection refused"));

            rateLimiter.recordFailure("anyUser");
        }

        @Test
        @DisplayName("Redis 异常时 clearAttempts 不抛异常")
        void clearAttempts_WhenRedisDown_ShouldNotThrow() {
            when(redisTemplate.delete(anyCollection())).thenThrow(new RuntimeException("connection refused"));

            rateLimiter.clearAttempts("anyUser");
        }
    }
}
