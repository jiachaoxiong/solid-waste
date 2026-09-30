package com.solidwaste.tool;

import com.solidwaste.ai.tool.AiTool;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link StatisticsTools} 单元测试
 * <p>
 * 两类断言，缺一不可：
 * <ol>
 *   <li><b>委托正确</b>：每个工具方法都要真正把请求转给 {@link StatisticsService}，
 *       并原样返回结果（工具层不该有自己的聚合逻辑，否则数据口径会分裂成两套）。</li>
 *   <li><b>工具被框架发现</b>：{@code @Tool} 注解一旦被误删/改名，模型侧会静默地
 *       少一个可调用能力 —— 用户看到的只是"AI 答不上来"，不会有任何报错。
 *       因此这里用 Spring AI 的 {@code MethodToolCallbackProvider} 真实提取一次回调，
 *       把"工具数量与名字"钉死。</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("StatisticsTools 单元测试")
class StatisticsToolsTest {

    @Mock
    private StatisticsService statisticsService;

    @InjectMocks
    private StatisticsTools statisticsTools;

    @Nested
    @DisplayName("委托给统计服务")
    class Delegation {

        @Test
        @DisplayName("平台概览 - 原样返回统计服务的对象")
        void shouldDelegateOverview() {
            OverviewVO overview = new OverviewVO();
            when(statisticsService.getOverview()).thenReturn(overview);

            assertThat(statisticsTools.getPlatformOverview()).isSameAs(overview);
            verify(statisticsService).getOverview();
        }

        @Test
        @DisplayName("区域统计 - 原样返回列表")
        void shouldDelegateRegionStats() {
            List<RegionStatsVO> stats = List.of(new RegionStatsVO());
            when(statisticsService.getRegionStats()).thenReturn(stats);

            assertThat(statisticsTools.getRegionStats()).isSameAs(stats);
        }

        @Test
        @DisplayName("分类统计 - 原样返回嵌套结构")
        void shouldDelegateCategoryStats() {
            List<Map<String, Object>> stats = List.of(Map.of("categoryName", "工业固废", "wasteCount", 10));
            when(statisticsService.getCategoryStats()).thenReturn(stats);

            assertThat(statisticsTools.getCategoryStats()).isSameAs(stats);
        }

        @Test
        @DisplayName("城市统计 - 原样返回列表")
        void shouldDelegateCityStats() {
            List<CityStatsVO> stats = List.of(new CityStatsVO());
            when(statisticsService.getCityStats()).thenReturn(stats);

            assertThat(statisticsTools.getCityStats()).isSameAs(stats);
        }

        /**
         * 模型完全可能不传 months（参数标了 required=false），
         * 此时必须回落到 12 个月，而不是把 null 传给服务层或当成 0（0 会被夹成 1 个月，
         * 用户问"最近趋势"却只看到一个月的数据）。
         */
        @Test
        @DisplayName("订单趋势 - months 为 null 时默认 12 个月")
        void shouldDefaultTrendMonths() {
            when(statisticsService.getOrderTrend(12)).thenReturn(List.of(new OrderTrendVO()));

            statisticsTools.getOrderTrend(null);

            verify(statisticsService).getOrderTrend(12);
        }

        @Test
        @DisplayName("订单趋势 - 显式传入月份时按原值转发")
        void shouldPassThroughTrendMonths() {
            when(statisticsService.getOrderTrend(6)).thenReturn(List.of());

            statisticsTools.getOrderTrend(6);

            verify(statisticsService).getOrderTrend(6);
        }
    }

    @Nested
    @DisplayName("工具注册契约")
    class ToolRegistration {

        /**
         * 把"AI 实际能调用到哪些工具"钉死。
         * <p>
         * 反事实：删掉任意一个方法的 {@code @Tool} 注解，或用错名字，本用例立即失败。
         * 这类问题的危害在于<b>不会报错</b> —— 模型只是少了一个能力，
         * 表现为"AI 偶尔答不出平台数据"，很难排查。
         */
        @Test
        @DisplayName("五个平台统计工具都能被 Spring AI 提取为可调用回调")
        void shouldExposeAllToolsToFramework() {
            ToolCallback[] callbacks = MethodToolCallbackProvider.builder()
                    .toolObjects(statisticsTools)
                    .build()
                    .getToolCallbacks();

            assertThat(Arrays.stream(callbacks).map(cb -> cb.getToolDefinition().name()))
                    .containsExactlyInAnyOrder(
                            "getPlatformOverview",
                            "getRegionStats",
                            "getCategoryStats",
                            "getCityStats",
                            "getOrderTrend");
        }

        /**
         * 每个工具都必须带非空描述 —— 描述是模型判断"该不该调用"的唯一依据，
         * 缺失时模型只能靠方法名猜，命中率会明显下降。
         */
        @Test
        @DisplayName("每个工具都有非空的描述")
        void shouldDescribeEveryTool() {
            ToolCallback[] callbacks = MethodToolCallbackProvider.builder()
                    .toolObjects(statisticsTools)
                    .build()
                    .getToolCallbacks();

            assertThat(callbacks).allSatisfy(cb ->
                    assertThat(cb.getToolDefinition().description()).isNotBlank());
        }

        /**
         * 守住安全边界：本类必须实现 {@link AiTool} 才会被 {@code AiConfig} 收集注册。
         * 若有人去掉 implements，工具会静默失效（编译也不会报错）。
         */
        @Test
        @DisplayName("实现了 AiTool 标记接口，才能被 AiConfig 自动注册")
        void shouldImplementAiToolMarker() {
            assertThat(statisticsTools).isInstanceOf(AiTool.class);
        }
    }
}
