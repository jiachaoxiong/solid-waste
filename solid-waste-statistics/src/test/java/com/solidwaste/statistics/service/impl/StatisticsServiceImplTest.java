package com.solidwaste.statistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.ProducerOverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * StatisticsServiceImpl 单元测试
 * <p>
 * 测试数据统计服务实现类的各项统计计算逻辑。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("数据统计服务实现 - 单元测试")
class StatisticsServiceImplTest {

    @Mock
    private ProducerEnterpriseMapper producerMapper;

    @Mock
    private DisposerEnterpriseMapper disposerMapper;

    @Mock
    private WasteInfoMapper wasteInfoMapper;

    @Mock
    private WasteCategoryMapper wasteCategoryMapper;

    @Mock
    private DisposalOrderMapper orderMapper;

    @InjectMocks
    private StatisticsServiceImpl statisticsService;

    // ==================== 平台概览测试 ====================

    @Nested
    @DisplayName("平台数据概览 - getOverview")
    class GetOverviewTests {

        @Test
        @DisplayName("应该正确返回平台数据概览")
        void shouldReturnOverview() {
            // Given
            when(producerMapper.selectCount(null)).thenReturn(10L);
            when(disposerMapper.selectCount(null)).thenReturn(5L);
            when(wasteInfoMapper.selectCount(null)).thenReturn(100L);

            // 已完成订单
            DisposalOrder completed1 = new DisposalOrder();
            completed1.setAgreedQuantity(new BigDecimal("50"));
            DisposalOrder completed2 = new DisposalOrder();
            completed2.setAgreedQuantity(new BigDecimal("30"));
            when(orderMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(completed1, completed2));
            // 订单全表计数（含已取消）—— 完成率的分母。
            // 注意用 any() 而不是 null：getOverview 会两次调用 selectCount，
            // 一次带"本月完成"的 wrapper、一次传 null 统计全表，两者在 mock 上是同一个方法，
            // 用 null 精确匹配会与另一次调用冲突并触发 Mockito 的严格桩校验。
            when(orderMapper.selectCount(any())).thenReturn(8L);

            // When
            OverviewVO result = statisticsService.getOverview();

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getTotalProducers()).isEqualTo(10);
            assertThat(result.getTotalDisposers()).isEqualTo(5);
            assertThat(result.getTotalWastePublished()).isEqualTo(100);
            assertThat(result.getTotalDisposalQuantity()).isEqualTo(80.0); // 50+30
            // 完成率 = 已完成 2 ÷ 全部 8 × 100 = 25.0
            // 这个断言同时守住一类历史缺陷：前端读 completionRate 却取不到值时会静默显示 0.0%
            assertThat(result.getCompletionRate()).isEqualTo(25.0);
        }

        @Test
        @DisplayName("一单都没有时完成率应为 0.0 而不是 NaN")
        void shouldReturnZeroCompletionRateWhenNoOrders() {
            when(producerMapper.selectCount(null)).thenReturn(0L);
            when(disposerMapper.selectCount(null)).thenReturn(0L);
            when(wasteInfoMapper.selectCount(null)).thenReturn(0L);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
            when(orderMapper.selectCount(any())).thenReturn(0L);

            OverviewVO result = statisticsService.getOverview();

            // 0/0 在浮点下是 NaN，会污染 JSON 序列化结果
            assertThat(result.getCompletionRate()).isEqualTo(0.0);
            assertThat(result.getCompletionRate()).isNotNaN();
        }

        @Test
        @DisplayName("当没有固废发布时资源化利用率应为0")
        void shouldReturnZeroRecyclingRateWhenNoWaste() {
            // Given
            when(producerMapper.selectCount(null)).thenReturn(5L);
            when(disposerMapper.selectCount(null)).thenReturn(3L);
            when(wasteInfoMapper.selectCount(null)).thenReturn(0L); // 无固废

            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            // When
            OverviewVO result = statisticsService.getOverview();

            // Then
            assertThat(result.getRecyclingRate()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("应该有本月新增固废和本月完成订单的统计")
        void shouldCountCurrentMonthData() {
            // Given
            when(producerMapper.selectCount(null)).thenReturn(10L);
            when(disposerMapper.selectCount(null)).thenReturn(5L);
            when(wasteInfoMapper.selectCount(null)).thenReturn(100L);

            DisposalOrder order = new DisposalOrder();
            order.setAgreedQuantity(new BigDecimal("20"));
            when(orderMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(order));

            // When
            OverviewVO result = statisticsService.getOverview();

            // Then
            assertThat(result.getNewWasteThisMonth()).isNotNull();
            assertThat(result.getCompletedOrdersThisMonth()).isNotNull();
        }
    }

    // ==================== 区域统计测试 ====================

    @Nested
    @DisplayName("区域统计 - getRegionStats")
    class GetRegionStatsTests {

        @Test
        @DisplayName("应该返回北京、天津、河北三地的统计数据")
        void shouldReturnThreeRegionStats() {
            // Given
            // 产生企业
            when(producerMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(3L);

            ProducerEnterprise beijingProducer = new ProducerEnterprise();
            beijingProducer.setId(1L);
            beijingProducer.setEnterpriseName("北京建筑公司");
            beijingProducer.setProvince("北京");

            ProducerEnterprise tianjinProducer = new ProducerEnterprise();
            tianjinProducer.setId(2L);
            tianjinProducer.setEnterpriseName("天津材料厂");
            tianjinProducer.setProvince("天津");

            ProducerEnterprise hebeiProducer = new ProducerEnterprise();
            hebeiProducer.setId(3L);
            hebeiProducer.setEnterpriseName("河北钢铁厂");
            hebeiProducer.setProvince("河北");

            // 每次查询不同省份返回对应企业
            when(producerMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(beijingProducer), List.of(tianjinProducer), List.of(hebeiProducer));

            when(disposerMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(2L);

            // 固废信息
            WasteInfo waste1 = new WasteInfo();
            waste1.setProducerId(1L);
            waste1.setQuantity(new BigDecimal("100"));

            WasteInfo waste2 = new WasteInfo();
            waste2.setProducerId(2L);
            waste2.setQuantity(new BigDecimal("50"));

            when(wasteInfoMapper.selectList(isNull()))
                    .thenReturn(List.of(waste1, waste2));

            // 已完成订单
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            // When
            List<RegionStatsVO> result = statisticsService.getRegionStats();

            // Then
            assertThat(result).hasSize(3);
            assertThat(result.get(0).getRegionName()).isEqualTo("北京");
            assertThat(result.get(1).getRegionName()).isEqualTo("天津");
            assertThat(result.get(2).getRegionName()).isEqualTo("河北");
        }

        @Test
        @DisplayName("当区域无固废时处置率应为0")
        void shouldReturnZeroDisposalRateWhenNoWasteInRegion() {
            // Given
            when(producerMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);

            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(1L);
            producer.setProvince("北京");
            when(producerMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            when(disposerMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
            when(wasteInfoMapper.selectList(isNull())).thenReturn(List.of());
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            // When
            List<RegionStatsVO> result = statisticsService.getRegionStats();

            // Then
            assertThat(result).hasSize(3);
            for (RegionStatsVO vo : result) {
                assertThat(vo.getWasteCount()).isZero();
                assertThat(vo.getDisposalRate()).isEqualTo(0.0);
            }
        }
    }

    // ==================== 分类统计测试 ====================

    @Nested
    @DisplayName("固废分类统计 - getCategoryStats")
    class GetCategoryStatsTests {

        @Test
        @DisplayName("应该按一级分类汇总固废数据")
        void shouldReturnCategoryStats() {
            // Given：两个一级分类
            WasteCategory cat1 = new WasteCategory();
            cat1.setId(1L);
            cat1.setCategoryName("建筑垃圾");
            cat1.setCategoryCode("BUILD");

            WasteCategory cat2 = new WasteCategory();
            cat2.setId(2L);
            cat2.setCategoryName("工业固废");
            cat2.setCategoryCode("INDUSTRY");

            when(wasteCategoryMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(cat1, cat2))  // 一级分类
                    .thenReturn(List.of())             // cat1子分类(空)
                    .thenReturn(List.of());            // cat2子分类(空)

            // 固废数据
            WasteInfo waste1 = new WasteInfo();
            waste1.setCategoryId(1L);
            waste1.setQuantity(new BigDecimal("200"));

            WasteInfo waste2 = new WasteInfo();
            waste2.setCategoryId(2L);
            waste2.setQuantity(new BigDecimal("150"));

            when(wasteInfoMapper.selectList(isNull())).thenReturn(List.of(waste1, waste2));

            // When
            List<Map<String, Object>> result = statisticsService.getCategoryStats();

            // Then
            assertThat(result).hasSize(2);
            assertThat(result.get(0).get("categoryName")).isEqualTo("建筑垃圾");
            assertThat(result.get(1).get("categoryName")).isEqualTo("工业固废");
        }

        @Test
        @DisplayName("当没有分类时应返回空列表")
        void shouldReturnEmptyListWhenNoCategories() {
            // Given
            when(wasteCategoryMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
            when(wasteInfoMapper.selectList(isNull())).thenReturn(List.of());

            // When
            List<Map<String, Object>> result = statisticsService.getCategoryStats();

            // Then
            assertThat(result).isEmpty();
        }
    }

    // ==================== 企业排名测试 ====================

    @Nested
    @DisplayName("企业排名 - getEnterpriseRanking")
    class GetEnterpriseRankingTests {

        @Test
        @DisplayName("应该按完成订单数降序排列企业")
        void shouldRankEnterprisesByCompletedOrders() {
            // Given
            DisposerEnterprise e1 = new DisposerEnterprise();
            e1.setId(1L);
            e1.setEnterpriseName("天津环保第一名");
            e1.setCity("天津");

            DisposerEnterprise e2 = new DisposerEnterprise();
            e2.setId(2L);
            e2.setEnterpriseName("北京环保第二名");
            e2.setCity("北京");

            when(disposerMapper.selectList(isNull())).thenReturn(List.of(e1, e2));

            // 企业1有3个完成订单，企业2有1个完成订单
            DisposalOrder o1 = buildCompletedOrder(1L, 4);
            DisposalOrder o2 = buildCompletedOrder(1L, 5);
            DisposalOrder o3 = buildCompletedOrder(1L, 4);
            DisposalOrder o4 = buildCompletedOrder(2L, 3);

            when(orderMapper.selectList(isNull())).thenReturn(List.of(o1, o2, o3, o4));

            // When
            List<Map<String, Object>> result = statisticsService.getEnterpriseRanking();

            // Then
            assertThat(result).hasSize(2);
            // 第一名应该是企业1（3个完成订单）
            assertThat(result.get(0).get("enterpriseName")).isEqualTo("天津环保第一名");
            assertThat((Long) result.get(0).get("completedOrders")).isEqualTo(3L);
            // 第二名应该是企业2（1个完成订单）
            assertThat(result.get(1).get("enterpriseName")).isEqualTo("北京环保第二名");
            assertThat((Long) result.get(1).get("completedOrders")).isEqualTo(1L);
        }

        @Test
        @DisplayName("当没有处置企业时应返回空列表")
        void shouldReturnEmptyListWhenNoEnterprises() {
            // Given
            when(disposerMapper.selectList(isNull())).thenReturn(List.of());
            when(orderMapper.selectList(isNull())).thenReturn(List.of());

            // When
            List<Map<String, Object>> result = statisticsService.getEnterpriseRanking();

            // Then
            assertThat(result).isEmpty();
        }

        /**
         * 构建已完成订单的辅助方法
         */
        private DisposalOrder buildCompletedOrder(Long disposerId, int rating) {
            DisposalOrder order = new DisposalOrder();
            order.setDisposerId(disposerId);
            order.setStatus(5); // 已完成
            order.setAgreedQuantity(new BigDecimal("10"));
            order.setRating(rating);
            return order;
        }
    }

    // ==================== 产生企业自己的工作台概览 ====================

    @Nested
    @DisplayName("产生企业概览 - getProducerOverview")
    class GetProducerOverviewTests {

        /**
         * 测试：两个指标都必须按当前企业过滤
         * <p>
         * 这是本方法存在的全部意义 —— 工作台曾误用平台级全表计数，
         * 导致没有发布过固废的新企业显示「我的固废 11 条」。
         */
        @Test
        @DisplayName("按企业过滤 - 固废数与订单数都限定在当前企业")
        void shouldScopeBothMetricsToCurrentEnterprise() {
            when(wasteInfoMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(3L);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(buildOrder(10L, 1), buildOrder(11L, 5)));

            ProducerOverviewVO vo = statisticsService.getProducerOverview(18L);

            assertThat(vo.getMyWasteCount()).isEqualTo(3L);
            assertThat(vo.getPartnerDisposers()).isEqualTo(2L);
        }

        /**
         * 测试：同一个处置企业的多个订单只算一家（去重）
         */
        @Test
        @DisplayName("去重 - 同一处置企业的多个订单只计一家")
        void shouldCountDistinctDisposers() {
            when(wasteInfoMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(buildOrder(10L, 1), buildOrder(10L, 3), buildOrder(10L, 5)));

            ProducerOverviewVO vo = statisticsService.getProducerOverview(1L);

            assertThat(vo.getPartnerDisposers()).isEqualTo(1L);
        }

        /**
         * 测试：disposer_id 为空的脏数据要被跳过而不是抛 NPE
         * <p>
         * {@code t_disposal_order.disposer_id} 在表结构上可空，不能假设一定有值。
         */
        @Test
        @DisplayName("脏数据 - disposer_id 为 null 时跳过而不是抛 NPE")
        void shouldSkipNullDisposerId() {
            when(wasteInfoMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class)))
                    .thenReturn(List.of(buildOrder(null, 1), buildOrder(10L, 1)));

            ProducerOverviewVO vo = statisticsService.getProducerOverview(1L);

            assertThat(vo.getPartnerDisposers()).isEqualTo(1L);
        }

        /**
         * 测试：新企业（既无固废也无订单）返回 0 而不是 null
         */
        @Test
        @DisplayName("新企业 - 无固废无订单时返回 0 而不是 null")
        void shouldReturnZeroForBrandNewEnterprise() {
            when(wasteInfoMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            ProducerOverviewVO vo = statisticsService.getProducerOverview(99L);

            assertThat(vo).isNotNull();
            assertThat(vo.getMyWasteCount()).isZero();
            assertThat(vo.getPartnerDisposers()).isZero();
        }

        /**
         * 构建订单的辅助方法（本测试只关心 disposer_id 与 status 两个字段）
         */
        private DisposalOrder buildOrder(Long disposerId, int status) {
            DisposalOrder order = new DisposalOrder();
            order.setDisposerId(disposerId);
            order.setStatus(status);
            return order;
        }
    }

    // ==================== 各城市固废发布量 ====================

    @Nested
    @DisplayName("各城市固废发布量 - getCityStats")
    class GetCityStatsTests {

        @Test
        @DisplayName("按产生企业所在城市分组，数量降序")
        void shouldGroupWasteByProducerCity() {
            ProducerEnterprise beijing = new ProducerEnterprise();
            beijing.setId(1L);
            beijing.setCity("北京市");
            ProducerEnterprise tianjin = new ProducerEnterprise();
            tianjin.setId(2L);
            tianjin.setCity("天津市");
            when(producerMapper.selectList(null)).thenReturn(List.of(beijing, tianjin));

            when(wasteInfoMapper.selectList(null)).thenReturn(List.of(
                    wasteOf(1L), wasteOf(1L), wasteOf(2L)));

            List<CityStatsVO> stats = statisticsService.getCityStats();

            assertThat(stats).hasSize(2);
            // 降序：北京市 2 条在前、天津市 1 条在后
            assertThat(stats.get(0).getCityName()).isEqualTo("北京市");
            assertThat(stats.get(0).getWasteCount()).isEqualTo(2L);
            assertThat(stats.get(1).getCityName()).isEqualTo("天津市");
            assertThat(stats.get(1).getWasteCount()).isEqualTo(1L);
        }

        @Test
        @DisplayName("产生企业查不到 / 城市为空时归入「未知」，不丢弃（保证各城市之和等于总数）")
        void shouldPutUnresolvableWasteIntoUnknownBucket() {
            ProducerEnterprise noCity = new ProducerEnterprise();
            noCity.setId(2L);
            // city 留空
            when(producerMapper.selectList(null)).thenReturn(List.of(noCity));

            when(wasteInfoMapper.selectList(null)).thenReturn(List.of(
                    wasteOf(2L),      // 企业存在但没有城市
                    wasteOf(999L),    // 企业根本查不到
                    wasteOf(null)));  // producer_id 为 null 的脏数据

            List<CityStatsVO> stats = statisticsService.getCityStats();

            assertThat(stats).hasSize(1);
            assertThat(stats.get(0).getCityName()).isEqualTo("未知");
            assertThat(stats.get(0).getWasteCount()).isEqualTo(3L);
        }

        @Test
        @DisplayName("数量并列时按城市名排序 —— 保证同样数据每次顺序一致（否则图表会跳动）")
        void shouldOrderTiesByCityName() {
            ProducerEnterprise a = new ProducerEnterprise();
            a.setId(1L);
            a.setCity("天津市");
            ProducerEnterprise b = new ProducerEnterprise();
            b.setId(2L);
            b.setCity("北京市");
            when(producerMapper.selectList(null)).thenReturn(List.of(a, b));
            when(wasteInfoMapper.selectList(null)).thenReturn(List.of(wasteOf(1L), wasteOf(2L)));

            List<CityStatsVO> stats = statisticsService.getCityStats();

            // 数量都是 1，按城市名升序 → 北京市 在 天津市 之前
            assertThat(stats).extracting(CityStatsVO::getCityName)
                    .containsExactly("北京市", "天津市");
        }

        @Test
        @DisplayName("没有固废时返回空列表而不是 null")
        void shouldReturnEmptyListWhenNoWaste() {
            when(producerMapper.selectList(null)).thenReturn(List.of());
            when(wasteInfoMapper.selectList(null)).thenReturn(List.of());

            assertThat(statisticsService.getCityStats()).isEmpty();
        }

        private WasteInfo wasteOf(Long producerId) {
            WasteInfo waste = new WasteInfo();
            waste.setProducerId(producerId);
            return waste;
        }
    }

    // ==================== 订单月度趋势 ====================

    @Nested
    @DisplayName("订单月度趋势 - getOrderTrend")
    class GetOrderTrendTests {

        @Test
        @DisplayName("返回连续自然月、无数据补 0，长度等于请求的月份数")
        void shouldReturnContinuousMonthsWithZeroFill() {
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            List<OrderTrendVO> trend = statisticsService.getOrderTrend(12);

            assertThat(trend).hasSize(12);
            // 最后一个月就是当月，且是从旧到新的升序
            assertThat(trend.get(11).getMonth()).isEqualTo(YearMonth.now().toString());
            assertThat(trend.get(0).getMonth())
                    .isEqualTo(YearMonth.now().minusMonths(11).toString());
            assertThat(trend).allSatisfy(row -> {
                assertThat(row.getCreatedOrders()).isZero();
                assertThat(row.getCompletedOrders()).isZero();
            });
        }

        @Test
        @DisplayName("按「事件发生月」归属：6月创建、9月完成的订单同时计入两个桶")
        void shouldAttributeByEventMonth() {
            LocalDateTime now = LocalDateTime.now();
            DisposalOrder order = new DisposalOrder();
            // 3 个月前创建、本月完成
            order.setCreateTime(now.minusMonths(3));
            order.setCompleteTime(now);
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(order));

            List<OrderTrendVO> trend = statisticsService.getOrderTrend(12);
            Map<String, OrderTrendVO> byMonth = trend.stream()
                    .collect(Collectors.toMap(OrderTrendVO::getMonth, r -> r));

            // 创建数记在 3 个月前那一格，完成数记在当月那一格
            assertThat(byMonth.get(YearMonth.now().minusMonths(3).toString()).getCreatedOrders())
                    .isEqualTo(1L);
            assertThat(byMonth.get(YearMonth.now().toString()).getCompletedOrders())
                    .isEqualTo(1L);
            // 因此"某月完成数 > 创建数"是完全正常的，不该被当成数据错误
            assertThat(byMonth.get(YearMonth.now().toString()).getCreatedOrders()).isZero();
        }

        @Test
        @DisplayName("窗口外的月份不会被计入（OR 条件捞进来的更早创建的订单要跳过）")
        void shouldIgnoreOrdersOutsideWindow() {
            DisposalOrder old = new DisposalOrder();
            old.setCreateTime(LocalDateTime.now().minusMonths(30)); // 超出 12 个月窗口
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(old));

            List<OrderTrendVO> trend = statisticsService.getOrderTrend(12);

            assertThat(trend).allSatisfy(row -> assertThat(row.getCreatedOrders()).isZero());
        }

        @Test
        @DisplayName("months 会被夹到 1~24：传 0 按 1 个月、传 1000 按 24 个月")
        void shouldClampMonths() {
            when(orderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());

            assertThat(statisticsService.getOrderTrend(0)).hasSize(1);
            assertThat(statisticsService.getOrderTrend(-5)).hasSize(1);
            assertThat(statisticsService.getOrderTrend(1000))
                    .hasSize(StatisticsService.MAX_TREND_MONTHS);
        }
    }
}
