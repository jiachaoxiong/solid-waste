package com.solidwaste.statistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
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
import java.util.List;
import java.util.Map;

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

            // When
            OverviewVO result = statisticsService.getOverview();

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getTotalProducers()).isEqualTo(10);
            assertThat(result.getTotalDisposers()).isEqualTo(5);
            assertThat(result.getTotalWastePublished()).isEqualTo(100);
            assertThat(result.getTotalDisposalQuantity()).isEqualTo(80.0); // 50+30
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
}
