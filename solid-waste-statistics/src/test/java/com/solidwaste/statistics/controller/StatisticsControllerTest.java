package com.solidwaste.statistics.controller;

import com.solidwaste.common.GlobalExceptionHandler;
import com.solidwaste.common.util.ClientIpResolver;
import com.solidwaste.common.util.RedisRateLimiter;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * StatisticsController 单元测试 —— 锁住「公开统计接口必须限流」这条可用性语义
 * <p>
 * 背景：6 个统计接口每次调用都会触发<b>全表扫描 + 内存聚合</b>（{@code selectList(null)}
 * 把固废表、订单表、企业表整表拉进 JVM），而它们<b>匿名可访问且此前完全不限流</b> ——
 * 攻击者对 {@code /api/public/statistics/overview} 并发压测即可打满连接池
 * （HikariCP maximum-pool-size=20）并因整表进 JVM 而 OOM。
 * 这是本项目最容易被外部触发的 DoS 面。
 * <p>
 * 本测试要求：<b>每个</b>公开统计接口都必须先过限流，且被限流时<b>不得</b>调用统计服务
 * （即不得触发任何数据库查询）。
 * <p>
 * 反事实验证：去掉任意一个接口的 {@code enforceIpRateLimit} 调用 →
 * {@link AllEndpointsMustBeRateLimited} 中对应用例失败。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("公开统计接口 StatisticsController")
class StatisticsControllerTest {

    private MockMvc mockMvc;

    @Mock
    private StatisticsService statisticsService;

    @Mock
    private RedisRateLimiter rateLimiter;

    @Mock
    private ClientIpResolver clientIpResolver;

    @InjectMocks
    private StatisticsController controller;

    /** 全部 6 个公开统计接口路径 */
    private static final String[] ALL_PATHS = {
            "/api/public/statistics/overview",
            "/api/public/statistics/region",
            "/api/public/statistics/category",
            "/api/public/statistics/ranking",
            "/api/public/statistics/city",
            "/api/public/statistics/order-trend",
    };

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        // 默认放行；限流用例会单独覆盖
        lenient().when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(59L);
        lenient().when(clientIpResolver.resolve(any())).thenReturn("203.0.113.1");
        // 统计服务返回空值即可 —— 本类只关心「是否被调用」，不关心返回内容
        lenient().when(statisticsService.getOverview()).thenReturn(new OverviewVO());
        lenient().when(statisticsService.getRegionStats()).thenReturn(List.of(new RegionStatsVO()));
        lenient().when(statisticsService.getCategoryStats()).thenReturn(List.of());
        lenient().when(statisticsService.getEnterpriseRanking()).thenReturn(List.of());
        lenient().when(statisticsService.getCityStats()).thenReturn(List.of(new CityStatsVO()));
        lenient().when(statisticsService.getOrderTrend(anyInt())).thenReturn(List.of(new OrderTrendVO()));
    }

    @Nested
    @DisplayName("限流覆盖")
    class AllEndpointsMustBeRateLimited {

        @ParameterizedTest
        @ValueSource(strings = {
                "/api/public/statistics/overview",
                "/api/public/statistics/region",
                "/api/public/statistics/category",
                "/api/public/statistics/ranking",
                "/api/public/statistics/city",
                "/api/public/statistics/order-trend",
        })
        @DisplayName("每个公开统计接口都必须先过限流 —— 漏一个就留一个 DoS 入口")
        void everyEndpointMustCallRateLimiter(String path) throws Exception {
            mockMvc.perform(get(path)).andExpect(status().isOk());

            verify(rateLimiter).tryAcquire(
                    eq("rate:stats:203.0.113.1"), eq(60), any(Duration.class));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "/api/public/statistics/overview",
                "/api/public/statistics/region",
                "/api/public/statistics/category",
                "/api/public/statistics/ranking",
                "/api/public/statistics/city",
                "/api/public/statistics/order-trend",
        })
        @DisplayName("被限流时返回 429，且绝不能调用统计服务（不得触发任何全表查询）")
        void rateLimitedRequestMustNotTouchDatabase(String path) throws Exception {
            when(rateLimiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(-1L);

            mockMvc.perform(get(path))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429));

            // 关键断言：被限流的请求连统计服务都不能进
            verify(statisticsService, never()).getOverview();
            verify(statisticsService, never()).getRegionStats();
            verify(statisticsService, never()).getCategoryStats();
            verify(statisticsService, never()).getEnterpriseRanking();
            verify(statisticsService, never()).getCityStats();
            verify(statisticsService, never()).getOrderTrend(anyInt());
        }

        @Test
        @DisplayName("6 个接口共用同一个计数器 —— 换接口不能绕过限制")
        void allEndpointsMustShareOneCounter() throws Exception {
            for (String path : ALL_PATHS) {
                mockMvc.perform(get(path)).andExpect(status().isOk());
            }

            // 6 次调用全部落在同一个 key 上（前缀 + IP），因此不会得到 6 倍配额
            verify(rateLimiter, org.mockito.Mockito.times(6)).tryAcquire(
                    eq("rate:stats:203.0.113.1"), eq(60), any(Duration.class));
        }

        @Test
        @DisplayName("限流维度必须是客户端 IP（由 ClientIpResolver 解析，防伪造）")
        void rateLimitKeyMustComeFromIpResolver() throws Exception {
            when(clientIpResolver.resolve(any())).thenReturn("10.1.2.3");

            mockMvc.perform(get("/api/public/statistics/overview")).andExpect(status().isOk());

            verify(rateLimiter).tryAcquire(eq("rate:stats:10.1.2.3"), eq(60), any(Duration.class));
        }
    }

    @Nested
    @DisplayName("接口契约（既有行为，不应被限流改动破坏）")
    class Contract {

        @Test
        @DisplayName("正常请求仍返回 200 + 统一 Result 包装")
        void normalRequestMustStillReturn200() throws Exception {
            mockMvc.perform(get("/api/public/statistics/overview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(200));
        }

        @Test
        @DisplayName("趋势接口的 months 参数仍按默认值 12 传递")
        void orderTrendMustKeepDefaultMonths() throws Exception {
            mockMvc.perform(get("/api/public/statistics/order-trend")).andExpect(status().isOk());

            verify(statisticsService).getOrderTrend(12);
        }

        @Test
        @DisplayName("趋势接口的 months 参数仍能正常传入")
        void orderTrendMustAcceptMonthsParam() throws Exception {
            mockMvc.perform(get("/api/public/statistics/order-trend").param("months", "6"))
                    .andExpect(status().isOk());

            verify(statisticsService).getOrderTrend(6);
        }
    }
}
