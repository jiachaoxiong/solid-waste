package com.solidwaste.transport.service.impl;

import com.solidwaste.common.BusinessException;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.transport.dto.RouteQueryDTO;
import com.solidwaste.transport.dto.RouteResultVO;
import com.solidwaste.transport.entity.TransportRoute;
import com.solidwaste.transport.mapper.RouteMapper;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * RouteServiceImpl 单元测试
 * <p>
 * 测试运输路线服务实现类的核心逻辑，包括路线计算、Redis缓存和订单路线计算。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("运输路线服务实现 - 单元测试")
class RouteServiceImplTest {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private RouteMapper routeMapper;

    @Mock
    private DisposalOrderMapper orderMapper;

    @Mock
    private WasteInfoMapper wasteInfoMapper;

    @Mock
    private ProducerEnterpriseMapper producerMapper;

    @Mock
    private DisposerEnterpriseMapper disposerMapper;

    @InjectMocks
    private RouteServiceImpl routeService;

    // ==================== 路线计算测试 ====================

    @Nested
    @DisplayName("计算运输路线 - calculateRoute")
    class CalculateRouteTests {

        @Test
        @DisplayName("缓存命中时应直接返回缓存结果（fromCache=true）")
        void shouldReturnCachedResultWhenCacheHit() {
            // Given
            RouteQueryDTO query = new RouteQueryDTO();
            query.setOriginLng(new BigDecimal("116.4074"));
            query.setOriginLat(new BigDecimal("39.9042"));
            query.setDestLng(new BigDecimal("117.2009"));
            query.setDestLat(new BigDecimal("39.0800"));

            // 模拟Redis中存在缓存数据
            String cachedJson = "{\"distanceKm\":120.5,\"estimatedHours\":2.0,\"estimatedCost\":964.0}";
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(cachedJson);

            // When
            RouteResultVO result = routeService.calculateRoute(query);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getFromCache()).isTrue();

            // 验证未执行数据库插入（因为缓存命中）
            verify(routeMapper, never()).insert(any(TransportRoute.class));
        }

        @Test
        @DisplayName("缓存未命中时应计算路线并写入缓存")
        void shouldCalculateRouteWhenCacheMiss() {
            // Given
            RouteQueryDTO query = new RouteQueryDTO();
            query.setOriginLng(new BigDecimal("116.4074"));
            query.setOriginLat(new BigDecimal("39.9042"));
            query.setDestLng(new BigDecimal("117.2009"));
            query.setDestLat(new BigDecimal("39.0800"));
            query.setOriginAddr("北京天安门");
            query.setDestAddr("天津之眼");

            // 模拟Redis缓存未命中
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);

            // 模拟持久化
            when(routeMapper.insert(any(TransportRoute.class))).thenReturn(1);

            // When
            RouteResultVO result = routeService.calculateRoute(query);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getFromCache()).isFalse();
            assertThat(result.getDistanceKm()).isGreaterThan(0);
            assertThat(result.getEstimatedHours()).isGreaterThan(0);
            assertThat(result.getEstimatedCost()).isGreaterThan(0);

            // 验证路线被持久化到MySQL
            verify(routeMapper).insert(any(TransportRoute.class));

            // 验证结果写入Redis缓存（TTL=24小时）
            verify(valueOperations).set(anyString(), anyString(), eq(24L), eq(TimeUnit.HOURS));
        }

        @Test
        @DisplayName("北京到天津距离大约100-140公里")
        void shouldApproximateDistanceBetweenBeijingAndTianjin() {
            // Given：北京天安门(116.397, 39.908) -> 天津之眼(117.201, 39.153)
            RouteQueryDTO query = new RouteQueryDTO();
            query.setOriginLng(new BigDecimal("116.397"));
            query.setOriginLat(new BigDecimal("39.908"));
            query.setDestLng(new BigDecimal("117.201"));
            query.setDestLat(new BigDecimal("39.153"));

            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);
            when(routeMapper.insert(any(TransportRoute.class))).thenReturn(1);

            // When
            RouteResultVO result = routeService.calculateRoute(query);

            // Then：北京到天津直线距离约100-140公里
            assertThat(result.getDistanceKm()).isBetween(100.0, 140.0);
            // 预估时间约1.7-2.3小时（按60km/h计算）
            assertThat(result.getEstimatedHours()).isBetween(1.5, 2.5);
            // 预估成本约800-1120元（按8元/km计算）
            assertThat(result.getEstimatedCost()).isBetween(800.0, 1120.0);
        }
    }

    // ==================== 订单路线计算测试 ====================

    @Nested
    @DisplayName("根据订单计算路线 - calculateRouteByOrder")
    class CalculateRouteByOrderTests {

        @Test
        @DisplayName("应该根据订单关联的固废和企业地址计算路线并回填订单")
        void shouldCalculateRouteByOrderAndUpdate() {
            // Given
            Long orderId = 1L;

            // 订单数据
            DisposalOrder order = new DisposalOrder();
            order.setId(orderId);
            order.setWasteId(10L);
            order.setDisposerId(50L);

            when(orderMapper.selectById(orderId)).thenReturn(order);

            // 固废存放位置
            WasteInfo waste = new WasteInfo();
            waste.setId(10L);
            waste.setLongitude(new BigDecimal("116.4074"));
            waste.setLatitude(new BigDecimal("39.9042"));
            waste.setStorageAddress("北京市朝阳区");
            when(wasteInfoMapper.selectById(10L)).thenReturn(waste);

            // 处置企业位置
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(50L);
            disposer.setLongitude(new BigDecimal("117.2009"));
            disposer.setLatitude(new BigDecimal("39.0800"));
            disposer.setAddress("天津市滨海新区");
            when(disposerMapper.selectById(50L)).thenReturn(disposer);

            // Redis缓存未命中
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);
            when(routeMapper.insert(any(TransportRoute.class))).thenReturn(1);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            // When
            RouteResultVO result = routeService.calculateRouteByOrder(orderId);

            // Then：验证路线结果
            assertThat(result).isNotNull();
            assertThat(result.getDistanceKm()).isGreaterThan(0);

            // 验证订单的运输信息被回填
            ArgumentCaptor<DisposalOrder> captor = ArgumentCaptor.forClass(DisposalOrder.class);
            verify(orderMapper).updateById(captor.capture());
            DisposalOrder updated = captor.getValue();
            assertThat(updated.getEstimatedDistance()).isNotNull();
            assertThat(updated.getEstimatedCost()).isNotNull();
            assertThat(updated.getTransportRoute()).isNotNull();
        }

        @Test
        @DisplayName("订单不存在时应抛出RuntimeException")
        void shouldThrowExceptionWhenOrderNotFound() {
            // Given
            Long orderId = 999L;
            when(orderMapper.selectById(orderId)).thenReturn(null);

            // When & Then
            assertThatThrownBy(() -> routeService.calculateRouteByOrder(orderId))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("订单不存在");

            verify(redisTemplate, never()).opsForValue();
        }

        // ==================== 坐标缺失时的显式校验 ====================
        // 背景：原先坐标缺失时不报错，而是带着 null 一路走到 Haversine 公式里抛空指针，
        // 被兜底处理器包装成 500「服务器内部错误，请联系管理员」。
        // 2026-09-26 实测：处置企业与其固废都没有经纬度，且前端**没有任何录入经纬度的输入框**，
        // 于是「运输路线」页对用户自建的数据必然报 500 —— 这是主路径，不是边界情况。
        // 下面四个用例锁定"必须给出可行动的原因，并且不写库、不写缓存"。

        @Test
        @DisplayName("固废信息不存在时应明确报错，而不是抛空指针")
        void shouldRejectWhenWasteMissing() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(26L);   // 种子数据里就存在这种"订单引用了不存在的固废"
            order.setDisposerId(50L);
            when(orderMapper.selectById(1L)).thenReturn(order);
            when(wasteInfoMapper.selectById(26L)).thenReturn(null);

            assertThatThrownBy(() -> routeService.calculateRouteByOrder(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("固废信息不存在");

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
            verify(routeMapper, never()).insert(any(TransportRoute.class));
        }

        @Test
        @DisplayName("固废缺少经纬度时应明确报错（实测踩到的就是这条）")
        void shouldRejectWhenWasteHasNoCoordinates() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(22L);
            order.setProducerId(1L);
            order.setDisposerId(19L);
            when(orderMapper.selectById(1L)).thenReturn(order);

            WasteInfo waste = new WasteInfo();
            waste.setId(22L);
            waste.setWasteName("钢渣");
            waste.setStorageAddress("北京市海淀区");
            // longitude / latitude 保持 null
            when(wasteInfoMapper.selectById(22L)).thenReturn(waste);

            // 处置企业存在（否则会先报"处置企业不存在"），但本用例不会走到终点解析
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(19L);
            when(disposerMapper.selectById(19L)).thenReturn(disposer);

            // 产生企业查不到（mock 默认返回 null）→ 连降级链也拿不到坐标
            assertThatThrownBy(() -> routeService.calculateRouteByOrder(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("固废的存放位置缺少经纬度坐标");

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
            verify(routeMapper, never()).insert(any(TransportRoute.class));
        }

        @Test
        @DisplayName("处置企业缺少经纬度时应明确报错（实测踩到的就是这条）")
        void shouldRejectWhenDisposerHasNoCoordinates() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(22L);
            order.setDisposerId(19L);
            when(orderMapper.selectById(1L)).thenReturn(order);

            WasteInfo waste = new WasteInfo();
            waste.setId(22L);
            waste.setLongitude(new BigDecimal("116.4074"));
            waste.setLatitude(new BigDecimal("39.9042"));
            when(wasteInfoMapper.selectById(22L)).thenReturn(waste);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(19L);
            disposer.setEnterpriseName("北京处理集团");
            // longitude / latitude 保持 null
            when(disposerMapper.selectById(19L)).thenReturn(disposer);

            assertThatThrownBy(() -> routeService.calculateRouteByOrder(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("处置企业的地址缺少经纬度坐标");

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
            verify(routeMapper, never()).insert(any(TransportRoute.class));
        }

        @Test
        @DisplayName("处置企业不存在时应明确报错")
        void shouldRejectWhenDisposerMissing() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(22L);
            order.setDisposerId(999L);
            when(orderMapper.selectById(1L)).thenReturn(order);

            WasteInfo waste = new WasteInfo();
            waste.setLongitude(new BigDecimal("116.4074"));
            waste.setLatitude(new BigDecimal("39.9042"));
            when(wasteInfoMapper.selectById(22L)).thenReturn(waste);
            when(disposerMapper.selectById(999L)).thenReturn(null);

            assertThatThrownBy(() -> routeService.calculateRouteByOrder(1L))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("处置企业不存在");

            verify(orderMapper, never()).updateById(any(DisposalOrder.class));
        }

        // ==================== 老数据的坐标降级链 ====================
        // 坐标推导是 2026-09-26 才补进保存流程的：在此之前创建的企业/固废坐标恒为 NULL，
        // 用户不该为了算一次路线而回去重存资料。下面两个用例锁定降级链，并显式固定它的已知局限。

        @Test
        @DisplayName("固废没有坐标时降级用产生企业的坐标（老数据不该算不出路线）")
        void shouldFallbackToProducerCoordinatesWhenWasteHasNone() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(22L);
            order.setProducerId(18L);
            order.setDisposerId(19L);
            when(orderMapper.selectById(1L)).thenReturn(order);

            // 固废没有坐标（老数据）
            WasteInfo waste = new WasteInfo();
            waste.setId(22L);
            waste.setStorageAddress("北京市海淀区");
            when(wasteInfoMapper.selectById(22L)).thenReturn(waste);

            // 产生企业有坐标（种子级精度）
            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(18L);
            producer.setCity("北京市");
            producer.setLongitude(new BigDecimal("116.1400"));
            producer.setLatitude(new BigDecimal("39.7300"));
            when(producerMapper.selectById(18L)).thenReturn(producer);

            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(19L);
            disposer.setLongitude(new BigDecimal("117.1901"));
            disposer.setLatitude(new BigDecimal("39.1252"));
            when(disposerMapper.selectById(19L)).thenReturn(disposer);

            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);
            when(routeMapper.insert(any(TransportRoute.class))).thenReturn(1);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            RouteResultVO result = routeService.calculateRouteByOrder(1L);

            // 北京(116.14,39.73) → 天津(117.1901,39.1252)，约 120 公里
            assertThat(result.getDistanceKm()).isBetween(80.0, 160.0);
        }

        @Test
        @DisplayName("谁都没有坐标时按城市中心点估算 —— 同城会算出 0 公里（已知局限，用测试固定住）")
        void shouldFallbackToCityCentroidAndYieldZeroForSameCity() {
            DisposalOrder order = new DisposalOrder();
            order.setId(1L);
            order.setWasteId(22L);
            order.setProducerId(18L);
            order.setDisposerId(19L);
            when(orderMapper.selectById(1L)).thenReturn(order);

            WasteInfo waste = new WasteInfo();
            waste.setId(22L);
            when(wasteInfoMapper.selectById(22L)).thenReturn(waste);

            // 产生企业也没有坐标，但有城市
            ProducerEnterprise producer = new ProducerEnterprise();
            producer.setId(18L);
            producer.setCity("北京市");
            when(producerMapper.selectById(18L)).thenReturn(producer);

            // 处置企业同样只有城市，且与产生企业同城
            DisposerEnterprise disposer = new DisposerEnterprise();
            disposer.setId(19L);
            disposer.setCity("北京市");
            when(disposerMapper.selectById(19L)).thenReturn(disposer);

            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(null);
            when(routeMapper.insert(any(TransportRoute.class))).thenReturn(1);
            when(orderMapper.updateById(any(DisposalOrder.class))).thenReturn(1);

            RouteResultVO result = routeService.calculateRouteByOrder(1L);

            // 两端都退化成"北京市中心点"这同一个坐标，于是距离为 0。
            // 这不是 bug 而是城市级坐标的固有精度 —— 页面会给出提示；
            // 想要有意义的同城里程必须提供更精确的坐标（表单手填/地图选点）。
            assertThat(result.getDistanceKm()).isZero();
            assertThat(result.getEstimatedCost()).isZero();
        }
    }

    // ==================== 缓存Key构建测试 ====================

    @Nested
    @DisplayName("Redis缓存Key构建")
    class CacheKeyTests {

        @Test
        @DisplayName("缓存Key应基于起点和终点经纬度构建")
        void shouldBuildCacheKeyFromCoordinates() {
            // Given
            RouteQueryDTO query = new RouteQueryDTO();
            query.setOriginLng(new BigDecimal("116.4074"));
            query.setOriginLat(new BigDecimal("39.9042"));
            query.setDestLng(new BigDecimal("117.2009"));
            query.setDestLat(new BigDecimal("39.0800"));

            // 模拟缓存命中
            when(redisTemplate.opsForValue()).thenReturn(valueOperations);
            when(valueOperations.get(anyString())).thenReturn(
                    "{\"distanceKm\":100.0,\"estimatedHours\":2.0,\"estimatedCost\":800.0}");

            // When
            routeService.calculateRoute(query);

            // Then：验证使用的缓存Key格式为 route:{lng}:{lat}:{lng}:{lat}
            verify(valueOperations).get(startsWith("route:116.4074:39.9042:117.2009:39.0800"));
        }
    }
}
