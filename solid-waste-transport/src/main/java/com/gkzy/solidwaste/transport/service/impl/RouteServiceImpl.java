package com.gkzy.solidwaste.transport.service.impl;

import cn.hutool.json.JSONUtil;
import com.gkzy.solidwaste.common.util.GeoUtil;
import com.gkzy.solidwaste.disposal.entity.DisposalOrder;
import com.gkzy.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.gkzy.solidwaste.transport.dto.RouteQueryDTO;
import com.gkzy.solidwaste.transport.dto.RouteResultVO;
import com.gkzy.solidwaste.transport.entity.TransportRoute;
import com.gkzy.solidwaste.transport.mapper.RouteMapper;
import com.gkzy.solidwaste.transport.service.RouteService;
import com.gkzy.solidwaste.waste.entity.WasteInfo;
import com.gkzy.solidwaste.waste.mapper.WasteInfoMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.TimeUnit;

/**
 * 运输路线服务实现
 * ★★★ 使用Redis缓存运输路线数据，避免重复调用GIS服务
 *
 * 缓存策略：
 * - Key格式: route:{起点lng}:{起点lat}:{终点lng}:{终点lat}
 * - TTL: 24小时
 * - 命中缓存直接返回，未命中则计算后写入Redis
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouteServiceImpl implements RouteService {

    private final RedisTemplate<String, String> redisTemplate;
    private final RouteMapper routeMapper;
    private final DisposalOrderMapper orderMapper;
    private final WasteInfoMapper wasteInfoMapper;
    private final ProducerEnterpriseMapper producerMapper;
    private final DisposerEnterpriseMapper disposerMapper;

    private static final String ROUTE_KEY_PREFIX = "route:";
    private static final long ROUTE_CACHE_TTL_HOURS = 24;
    private static final double COST_PER_KM = 8.0; // 每公里运输成本8元

    @Override
    public RouteResultVO calculateRoute(RouteQueryDTO query) {
        // 1. 构建Redis缓存Key
        String cacheKey = String.format("%s%s:%s:%s:%s",
                ROUTE_KEY_PREFIX,
                query.getOriginLng(), query.getOriginLat(),
                query.getDestLng(), query.getDestLat());

        // 2. ★ 优先查询Redis缓存
        String cached = redisTemplate.opsForValue().get(cacheKey);
        if (cached != null) {
            log.info("运输路线命中Redis缓存: {}", cacheKey);
            RouteResultVO result = JSONUtil.toBean(cached, RouteResultVO.class);
            result.setFromCache(true);
            return result;
        }

        // 3. 缓存未命中，使用Haversine公式计算距离
        log.info("运输路线缓存未命中，开始计算: {}", cacheKey);
        double distanceKm = GeoUtil.calculateDistance(
                query.getOriginLng().doubleValue(), query.getOriginLat().doubleValue(),
                query.getDestLng().doubleValue(), query.getDestLat().doubleValue());
        double estimatedHours = GeoUtil.estimateTime(distanceKm, 60);
        double estimatedCost = GeoUtil.estimateCost(distanceKm, COST_PER_KM);

        // 4. 构建结果
        RouteResultVO result = new RouteResultVO();
        result.setDistanceKm(round(distanceKm, 2));
        result.setEstimatedHours(round(estimatedHours, 2));
        result.setEstimatedCost(round(estimatedCost, 2));
        result.setFromCache(false);

        // 5. 将路线数据持久化到MySQL
        TransportRoute route = new TransportRoute();
        route.setOriginAddr(query.getOriginAddr() != null ? query.getOriginAddr() :
                String.format("起点(%.4f,%.4f)", query.getOriginLng(), query.getOriginLat()));
        route.setOriginLng(query.getOriginLng());
        route.setOriginLat(query.getOriginLat());
        route.setDestAddr(query.getDestAddr() != null ? query.getDestAddr() :
                String.format("终点(%.4f,%.4f)", query.getDestLng(), query.getDestLat()));
        route.setDestLng(query.getDestLng());
        route.setDestLat(query.getDestLat());
        route.setDistanceKm(BigDecimal.valueOf(round(distanceKm, 2)));
        route.setEstimatedHours(BigDecimal.valueOf(round(estimatedHours, 2)));
        route.setRouteDetail(JSONUtil.toJsonStr(result));
        routeMapper.insert(route);

        // 6. ★ 写入Redis缓存（TTL 24小时）
        redisTemplate.opsForValue().set(cacheKey, JSONUtil.toJsonStr(result),
                ROUTE_CACHE_TTL_HOURS, TimeUnit.HOURS);
        log.info("运输路线已写入Redis缓存: {}", cacheKey);

        return result;
    }

    @Override
    public RouteResultVO calculateRouteByOrder(Long orderId) {
        DisposalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new RuntimeException("订单不存在");
        }

        // 获取固废存放位置
        WasteInfo waste = wasteInfoMapper.selectById(order.getWasteId());
        // 获取处置企业位置
        DisposerEnterprise disposer = disposerMapper.selectById(order.getDisposerId());

        RouteQueryDTO query = new RouteQueryDTO();
        if (waste != null && waste.getLongitude() != null && waste.getLatitude() != null) {
            query.setOriginLng(waste.getLongitude());
            query.setOriginLat(waste.getLatitude());
            query.setOriginAddr(waste.getStorageAddress());
        }
        if (disposer != null && disposer.getLongitude() != null && disposer.getLatitude() != null) {
            query.setDestLng(disposer.getLongitude());
            query.setDestLat(disposer.getLatitude());
            query.setDestAddr(disposer.getAddress());
        }

        RouteResultVO result = calculateRoute(query);

        // 回填订单的运输信息
        order.setTransportRoute(JSONUtil.toJsonStr(result));
        order.setEstimatedDistance(BigDecimal.valueOf(result.getDistanceKm()));
        order.setEstimatedCost(BigDecimal.valueOf(result.getEstimatedCost()));
        orderMapper.updateById(order);

        return result;
    }

    private double round(double value, int places) {
        return BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP).doubleValue();
    }
}
