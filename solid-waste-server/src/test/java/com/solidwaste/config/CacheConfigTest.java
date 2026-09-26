package com.solidwaste.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CacheConfig 单元测试 —— 锁住"缓存故障不能让接口挂掉"这条语义
 * <p>
 * 背景（2026-09-26 真实事故）：Redis 里存着旧版实体序列化出来的对象（实体没显式声明
 * {@code serialVersionUID}，加字段后 UID 变化），读取时抛 {@code SerializationException}。
 * Spring 默认的 {@code SimpleCacheErrorHandler} 会把这个异常<b>原样抛给调用方</b>,
 * 于是一次缓存读取失败直接把整个请求打成 500「服务器内部错误」——
 * 而数据源（数据库）好好的，用户却打不开「企业信息」页。
 * <p>
 * 本测试要求：任何一类缓存操作失败都<b>不得向上抛</b>，且读失败时要顺手清掉那条坏缓存。
 *
 * @author solid-waste
 */
@DisplayName("缓存配置 CacheConfig")
class CacheConfigTest {

    private final CacheErrorHandler handler = new CacheConfig().errorHandler();

    @Test
    @DisplayName("读缓存失败：不抛异常，并把这条坏缓存清掉（否则每次请求都会重复失败）")
    void shouldSwallowGetErrorAndEvictBadEntry() {
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("enterprise");
        Object key = "disposer:userId:57";

        assertThatCode(() -> handler.handleCacheGetError(
                new IllegalStateException("Cannot deserialize"), cache, key))
                .doesNotThrowAnyException();

        verify(cache).evict(key);
    }

    @Test
    @DisplayName("连清除都失败时也必须只记日志，绝不再往上抛")
    void shouldNotPropagateWhenEvictAlsoFails() {
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("enterprise");
        doThrow(new IllegalStateException("Redis 不可用")).when(cache).evict("k");

        assertThatCode(() -> handler.handleCacheGetError(
                new IllegalStateException("Cannot deserialize"), cache, "k"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("写/清除/清空缓存失败同样不抛（缓存只是加速层，回源即可）")
    void shouldSwallowPutEvictAndClearErrors() {
        Cache cache = mock(Cache.class);
        when(cache.getName()).thenReturn("enterprise");
        RuntimeException boom = new IllegalStateException("Redis 不可用");

        assertThatCode(() -> handler.handleCachePutError(boom, cache, "k", "v"))
                .doesNotThrowAnyException();
        assertThatCode(() -> handler.handleCacheEvictError(boom, cache, "k"))
                .doesNotThrowAnyException();
        assertThatCode(() -> handler.handleCacheClearError(boom, cache))
                .doesNotThrowAnyException();
    }
}
