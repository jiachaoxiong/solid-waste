package com.solidwaste.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 登录频率限制器单元测试 —— 验证登录失败计数、锁定和清除逻辑
 *
 * @author solid-waste
 */
@DisplayName("登录频率限制器 LoginRateLimiter 单元测试")
class LoginRateLimiterTest {

    private LoginRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new LoginRateLimiter();
    }

    @Nested
    @DisplayName("isLocked 锁定检查")
    class IsLockedTests {

        @Test
        @DisplayName("新 key 初始状态应为未锁定（返回 0）")
        void isLocked_NewKey_ShouldReturnZero() {
            long remaining = rateLimiter.isLocked("newUser");

            assertThat(remaining).isZero();
        }

        // 注意：isLocked 内部使用 ConcurrentHashMap，不接受 null key
        // 业务层（AuthServiceImpl）在调用前已保证 key 不为 null

        @Test
        @DisplayName("失败次数未达到阈值时不应锁定")
        void isLocked_BelowThreshold_ShouldReturnZero() {
            String key = "testUser";
            // 记录 4 次失败（阈值为 5）
            for (int i = 0; i < 4; i++) {
                rateLimiter.recordFailure(key);
            }

            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("失败次数达到阈值（5次）后应被锁定")
        void isLocked_AtThreshold_ShouldLock() {
            String key = "testUser";
            // 记录 5 次失败，达到阈值
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }

            long remaining = rateLimiter.isLocked(key);
            // 应返回剩余锁定秒数（大于 0，小于 900 秒）
            assertThat(remaining).isPositive().isLessThanOrEqualTo(900);
        }
    }

    @Nested
    @DisplayName("recordFailure 记录失败")
    class RecordFailureTests {

        @Test
        @DisplayName("记录一次失败后 key 应存在于记录中")
        void recordFailure_ShouldStoreRecord() {
            String key = "user1";
            rateLimiter.recordFailure(key);

            // 记录一次后不应该被锁定（未到阈值）
            assertThat(rateLimiter.isLocked(key)).isZero();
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
            // 记录 10 次失败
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
            // 先记录失败达到锁定状态
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }
            assertThat(rateLimiter.isLocked(key)).isPositive();

            // 清除后应恢复为未锁定
            rateLimiter.clearAttempts(key);
            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("清除后重新记录失败应从 0 开始计数")
        void clearAttempts_ThenRecord_ShouldStartFresh() {
            String key = "user1";
            // 锁定并清除
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key);
            }
            rateLimiter.clearAttempts(key);

            // 重新记录 1 次失败
            rateLimiter.recordFailure(key);
            // 不应被锁定（只失败了 1 次）
            assertThat(rateLimiter.isLocked(key)).isZero();
        }

        @Test
        @DisplayName("清除不存在的 key 不应抛异常")
        void clearAttempts_NonExistentKey_ShouldNotThrow() {
            // 清除一个从未记录的 key，不应抛异常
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

            // key1 达到锁定阈值
            for (int i = 0; i < 5; i++) {
                rateLimiter.recordFailure(key1);
            }

            // key2 只记录了 2 次失败
            rateLimiter.recordFailure(key2);
            rateLimiter.recordFailure(key2);

            // key1 应被锁定
            assertThat(rateLimiter.isLocked(key1)).isPositive();
            // key2 不应被锁定
            assertThat(rateLimiter.isLocked(key2)).isZero();
        }
    }
}
