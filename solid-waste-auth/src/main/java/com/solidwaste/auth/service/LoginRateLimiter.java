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
 * <p>
 * <b>窗口语义（读代码时最容易误解的地方）</b>
 * <ol>
 *   <li>计数键 {@code login:fail:<key>} 的 TTL <b>只在第一次失败时</b>设置，
 *       后续失败只做 INCR、不再续期 —— 因此这是一个<b>固定窗口</b>（从首次失败起算 5 分钟），
 *       而不是"最后一次失败后 5 分钟"的滑动窗口。</li>
 *   <li>计数达到 5 次时写入锁定键 {@code login:lock:<key>}（TTL 15 分钟）；
 *       若在锁定期间仍有人调用 {@code recordFailure}（例如并发请求已越过 isLocked 判断），
 *       锁定键会被重新 SET，从而把锁定期"续期"。</li>
 *   <li>窗口结束后计数键自动消失，无需手动清理；这也顺带解决了旧版进程内 Map
 *       条目无限增长导致的内存 DoS 问题。</li>
 * </ol>
 * <p>
 * <b>已知局限（设计边界，不是 bug，但评估安全时需要知道）</b>
 * <ul>
 *   <li><b>只按用户名限流，没有按来源 IP 限流</b>：分散式撞库（对大量账号各试一两次）
 *       完全不受本类约束。方法参数命名为 {@code key} 并注释"用户名或 IP"，
 *       但当前唯一调用方 {@code AuthServiceImpl#login} 传的是用户名。</li>
 *   <li><b>键未做归一化</b>：{@code key} 按原样拼进 Redis key，不 trim、不转大小写。
 *       而用户表查询走的是数据库排序规则（MySQL 默认不区分大小写），
 *       于是 {@code Admin} 与 {@code admin} 可能命中<b>同一个账号</b>却记在<b>两个</b>计数键上 ——
 *       攻击者只要变换大小写就能把每 5 分钟的可尝试次数放大数倍。
 *       若要封堵，应在调用方统一 {@code trim().toLowerCase()} 后再传入。</li>
 *   <li><b>键空间无环境前缀</b>：多个环境共用同一个 Redis 实例（或同一个 db）时会互相污染计数。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginRateLimiter {

    /** 最大失败次数 —— 达到该值即锁定，取等号（第 5 次失败就锁） */
    private static final int MAX_ATTEMPTS = 5;

    /** 失败计数窗口 —— 固定窗口，从首次失败开始计时，中途失败不续期 */
    private static final Duration WINDOW = Duration.ofMinutes(5);

    /** 锁定时长 —— 锁定键的 TTL，过期后自动解锁，无需人工介入 */
    private static final Duration LOCK = Duration.ofMinutes(15);

    /** 失败计数 key 前缀 —— 完整 key 形如 {@code login:fail:<key>}，值是失败次数字符串 */
    private static final String FAIL_KEY_PREFIX = "login:fail:";

    /** 锁定标记 key 前缀 —— 完整 key 形如 {@code login:lock:<key>}，值固定为 "1"，仅靠 TTL 生效 */
    private static final String LOCK_KEY_PREFIX = "login:lock:";

    /**
     * Redis 字符串模板 —— 由 {@code @RequiredArgsConstructor} 构造器注入
     * <p>
     * 这里刻意使用 {@code StringRedisTemplate} 而非 {@code RedisTemplate<String,Object>}：
     * 计数器只需要数字字符串，省去序列化器配置，也避免 JDK 序列化产生的二进制值无法在 redis-cli 中查看。
     */
    private final StringRedisTemplate redisTemplate;

    /**
     * 检查是否被锁定
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>返回值是<b>剩余锁定秒数</b>而不是布尔值，调用方可直接用它拼提示文案。</li>
     *   <li>只有 {@code ttl > 0} 才算锁定：Redis 的 {@code -1}（键存在但没有过期时间）
     *       和 {@code -2}（键不存在）都会被归为"未锁定"。
     *       因此若锁定键被人为写成了永久键，限流将<b>静默失效</b>。</li>
     *   <li>{@code key} 为 null 时不会抛异常，字符串拼接会得到字面量 {@code "null"}，
     *       即所有 null 调用方共用一个计数键 —— 虽然不会崩溃，但语义上是错的。</li>
     *   <li>Redis 异常时降级为"不限制"（返回 0），并记录 error 日志便于告警。</li>
     * </ul>
     *
     * @param key 限流维度键，当前调用方传的是用户名；不允许 null，但为 null 时不会抛异常（会拼成 "null"）
     * @return 剩余锁定秒数（0 表示未锁定或已降级放行），非负
     */
    public long isLocked(String key) {
        try {
            // 只查 TTL 而不查值：锁定键存在即代表被锁，值固定为 "1"，无需读取
            Long ttl = redisTemplate.getExpire(lockKey(key), TimeUnit.SECONDS);
            // ttl 可能为 null（连接/管道异常）或 -1/-2，这些一律按"未锁定"处理
            return (ttl != null && ttl > 0) ? ttl : 0L;
        } catch (Exception e) {
            // fail-open：限流组件故障不能阻断登录，宁可暂时不限制也要保证业务可用
            // 用 error 级别是为了让监控能发现"限流已失效"这一安全降级状态
            log.error("登录限流检查失败，本次降级为不限制: key={}", key, e);
            return 0L;
        }
    }

    /**
     * 记录一次登录失败；失败次数达到阈值时写入锁定标记
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>计数与"写锁定标记"是<b>两次独立的 Redis 调用</b>，不是原子操作；
     *       并发失败可能让计数略超阈值，但不会漏锁（判定用的是 &gt;=）。</li>
     *   <li>INCR 返回 null（极端情况下如被 MULTI 包裹、或连接异常但未抛错）时直接返回，
     *       本次失败不计入 —— 属于静默丢计数，不会影响登录流程。</li>
     *   <li>方法<b>不抛异常</b>：限流记录失败绝不能让登录接口返回 500。</li>
     *   <li>若在已锁定状态下继续调用，会把锁定键重新 SET 从而续期 15 分钟（见类注释）。</li>
     * </ul>
     *
     * @param key 限流维度键，当前调用方传的是用户名；为 null 时会被拼成字面量 "null"
     */
    public void recordFailure(String key) {
        try {
            String failKey = failKey(key);
            // INCR 保证并发安全：Redis 单命令原子，多个实例同时失败也不会丢计数
            Long count = redisTemplate.opsForValue().increment(failKey);
            if (count == null) {
                // 拿不到计数就放弃本次记录，避免误判阈值
                return;
            }
            if (count == 1L) {
                // 仅在首次失败时设置窗口 TTL，保证窗口从第一次失败起算
                // 后续失败不再续期，因此窗口是"固定窗口"而非"滑动窗口"
                redisTemplate.expire(failKey, WINDOW);
            }
            if (count >= MAX_ATTEMPTS) {
                // 达到阈值即写锁定标记；用 set(key, value, Duration) 让锁定有绝对过期时间
                // 用 >= 而非 ==：即使因并发导致计数跳过 5，也仍会锁定
                redisTemplate.opsForValue().set(lockKey(key), "1", LOCK);
            }
        } catch (Exception e) {
            // 只记录日志：计数失败等价于"本次不做限流"，不影响用户登录
            log.error("记录登录失败次数失败: key={}", key, e);
        }
    }

    /**
     * 登录成功后清除失败计数与锁定标记
     * <p>
     * <b>注意</b>
     * <ul>
     *   <li>两个键<b>一次 DEL</b> 完成，避免两次往返之间出现"计数已清、锁还在"的中间态。</li>
     *   <li>删除不存在的键不会报错，因此本方法对未失败过的用户名是安全的幂等操作。</li>
     *   <li>使用 {@code List.of(...)} 而不是 {@code Collections.emptyList()} 之类的可变集合：
     *       有元素才调用 {@code delete(Collection)}，规避 Spring Data Redis 对空集合的
     *       参数校验异常（"Collection must not be empty"）。</li>
     *   <li>即使清除失败也只记日志：最坏结果是用户多被限制一会儿，不影响本次登录成功。</li>
     * </ul>
     *
     * @param key 限流维度键，须与 {@link #recordFailure}/{@link #isLocked} 使用<b>完全相同</b>的字符串，
     *            否则会清了个寂寞；为 null 时会拼成字面量 "null"
     */
    public void clearAttempts(String key) {
        try {
            // 计数键与锁定键一起删：只删其一会导致"计数归零但仍被锁定"的矛盾状态
            redisTemplate.delete(List.of(failKey(key), lockKey(key)));
        } catch (Exception e) {
            log.error("清除登录失败计数失败: key={}", key, e);
        }
    }

    /**
     * 拼接失败计数键 —— {@code login:fail:<key>}
     * <p>
     * 注意：{@code key} 为 null 时结果为 {@code "login:fail:null"}，不会抛 NPE；
     * 拼接用 {@code +} 而非格式化，语义一致且更直观。
     *
     * @param key 限流维度键，可为 null
     * @return Redis 中失败计数的完整键名
     */
    private String failKey(String key) {
        return FAIL_KEY_PREFIX + key;
    }

    /**
     * 拼接锁定标记键 —— {@code login:lock:<key>}
     * <p>
     * 与 {@link #failKey} 使用不同前缀，两类键互不干扰；
     * 由于前缀之间不存在包含关系，不会出现"误删另一个键"的情况。
     *
     * @param key 限流维度键，可为 null
     * @return Redis 中锁定标记的完整键名
     */
    private String lockKey(String key) {
        return LOCK_KEY_PREFIX + key;
    }
}
