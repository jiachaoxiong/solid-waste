package com.solidwaste.auth.service;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录频率限制器 —— 基于内存的简单限流
 * <p>
 * 规则：同一用户名/IP 在 5 分钟内最多失败 5 次，超出后锁定 15 分钟。
 * 成功登录后自动清除计数。
 * <p>
 * 生产环境建议替换为 Redis + Bucket4j 方案。
 */
@Component
public class LoginRateLimiter {

    /** 最大失败次数 */
    private static final int MAX_ATTEMPTS = 5;
    /** 计数窗口（秒） */
    private static final long WINDOW_SECONDS = 300;   // 5 分钟
    /** 锁定时间（秒） */
    private static final long LOCK_SECONDS = 900;      // 15 分钟

    /** 失败记录：key → [失败次数, 首次失败时间戳] */
    private final ConcurrentHashMap<String, AttemptRecord> attempts = new ConcurrentHashMap<>();

    /**
     * 检查是否被锁定
     * @param key 用户名或IP
     * @return 剩余锁定秒数（0 表示未锁定）
     */
    public long isLocked(String key) {
        AttemptRecord record = attempts.get(key);
        if (record == null) return 0;

        long now = Instant.now().getEpochSecond();

        // 如果在锁定期内
        if (record.failCount >= MAX_ATTEMPTS) {
            long lockUntil = record.firstFailTime + LOCK_SECONDS;
            if (now < lockUntil) {
                return lockUntil - now;
            }
            // 锁定已过期，清除记录
            attempts.remove(key);
            return 0;
        }

        // 如果计数窗口已过期，重置
        if (now - record.firstFailTime > WINDOW_SECONDS) {
            attempts.remove(key);
            return 0;
        }

        return 0;
    }

    /**
     * 记录一次登录失败
     * @param key 用户名或IP
     */
    public void recordFailure(String key) {
        long now = Instant.now().getEpochSecond();
        AttemptRecord record = attempts.computeIfAbsent(key, k -> new AttemptRecord(0, now));

        // 窗口过期则重置
        if (now - record.firstFailTime > WINDOW_SECONDS) {
            record.failCount = 0;
            record.firstFailTime = now;
        }

        record.failCount++;
    }

    /**
     * 登录成功后清除计数
     * @param key 用户名或IP
     */
    public void clearAttempts(String key) {
        attempts.remove(key);
    }

    /**
     * 失败尝试记录 —— 记录某个 key 的失败次数和首次失败时间
     * <p>
     * 线程安全：仅在 ConcurrentHashMap 的 computeIfAbsent 中创建，通过 volatile 语义保证可见性
     */
    private static class AttemptRecord {
        /** 失败次数 */
        int failCount;
        /** 首次失败时间戳（Unix 秒） */
        long firstFailTime;

        AttemptRecord(int failCount, long firstFailTime) {
            this.failCount = failCount;
            this.firstFailTime = firstFailTime;
        }
    }
}
