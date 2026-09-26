package com.solidwaste.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.SimpleCacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * 缓存配置 —— 让**缓存故障降级为"慢一点"，而不是让接口挂掉**
 * <p>
 * <b>为什么需要这个类（2026-09-26 真实事故）</b>：
 * 处置端的「企业信息」页整页空白并弹出「服务器内部错误，请联系管理员」，而库里数据好好的。
 * 日志给出了根因：
 * <pre>
 * SerializationException: Cannot deserialize
 *   Caused by: InvalidClassException: ...DisposerEnterprise;
 *     local class incompatible: stream classdesc serialVersionUID = 6524205041643599742,
 *                               local class serialVersionUID = 7394063563297719478
 * </pre>
 * 即 Redis 里存的是**旧版实体**序列化出来的对象（JDK 序列化），而给实体加了一个字段
 * （V3 迁移加的 {@code description}）后，编译期算出的 serialVersionUID 变了，
 * 历史缓存值再也反序列化不了。Spring 默认的 {@link SimpleCacheErrorHandler} 会把这类异常
 * <b>原样抛给调用方</b> —— 一次缓存读取失败直接把整个请求打成 500。
 * <p>
 * 而缓存只是"加速层"，数据源永远是数据库：读失败应当当作**缓存未命中**继续查库。
 * 本类就是把这个语义落地。
 * <p>
 * <b>注意</b>
 * <ul>
 *   <li>降级不等于"看不见"：读取失败会记 {@code warn} 日志并带上缓存名与键，
 *       同时**顺手把这条坏缓存删掉**，让它下次重新写入 —— 否则每次请求都会重复失败。</li>
 *   <li>写入/清除失败只记日志：缓存没写进去不影响业务结果，下一次读会回源。</li>
 *   <li>本类<b>不</b>解决"序列化格式脆弱"这个根因：另外两层防护是
 *       实体显式声明 {@code serialVersionUID}（见 {@code BaseEntity} 的注释与
 *       {@code EntitySerialVersionUidTest}）和 {@code spring.cache.redis.time-to-live}（脏缓存最多存活 30 分钟）。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Slf4j
@Configuration
public class CacheConfig implements CachingConfigurer {

    /**
     * 替换 Spring 默认的"抛异常"缓存错误处理器
     * <p>
     * 注意：{@code @EnableCaching} 在 {@code SolidWasteApplication} 上，
     * 容器里只要存在实现了 {@link CachingConfigurer} 的 Bean，其 {@code errorHandler()}
     * 就会被 {@code ProxyCachingConfiguration} 采纳（查找顺序为容器内的 CachingConfigurer Bean）。
     *
     * @return 只记录日志、不影响主流程的错误处理器
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {

            /**
             * 读缓存失败 —— 必须返回 null（等同于"未命中"），让调用方继续走数据库。
             * <p>
             * 这里额外做一步自愈：把读不出来的键删掉，避免它每次都拖慢并报错。
             */
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("读取缓存失败，已按未命中处理并清除该键：cache={}, key={}, 原因={}",
                        cache.getName(), key, exception.getMessage());
                try {
                    cache.evict(key);
                } catch (RuntimeException evictError) {
                    // 清除本身也可能失败（例如 Redis 不可用）—— 那就只留日志，绝不再往上抛
                    log.warn("清除坏缓存失败：cache={}, key={}", cache.getName(), key, evictError);
                }
            }

            /** 写缓存失败 —— 缓存没写进去不影响业务，下次读回源即可 */
            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("写入缓存失败（不影响本次业务）：cache={}, key={}, 原因={}",
                        cache.getName(), key, exception.getMessage());
            }

            /** 清除缓存失败 —— 记日志，交由 TTL 兜底过期 */
            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                log.warn("清除缓存失败（数据仍是新的，只是缓存可能偏旧）：cache={}, key={}, 原因={}",
                        cache.getName(), key, exception.getMessage());
            }

            /** 清空缓存失败 —— 同上 */
            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("清空缓存失败：cache={}, 原因={}", cache.getName(), exception.getMessage());
            }
        };
    }
}
