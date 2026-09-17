package com.solidwaste.transport.service;

import com.solidwaste.transport.dto.RouteQueryDTO;
import com.solidwaste.transport.dto.RouteResultVO;

/**
 * 运输路线服务接口
 * <p>
 * 负责固废运输路线的计算，使用Haversine公式计算球面距离，
 * 并结合Redis缓存提高查询效率，避免重复调用GIS计算。
 *
 * @author solid-waste
 */
public interface RouteService {

    /**
     * 计算运输路线（优先Redis缓存）
     * <p>
     * 根据起终点经纬度计算球面距离，估算时间和成本。
     * 优先从Redis缓存获取，缓存未命中则计算后写入缓存（TTL=24小时）。
     *
     * @param query 路线查询参数，包含起终点坐标和地址
     * @return 路线结果VO，含距离、预估时间、预估成本和是否命中缓存标识
     */
    RouteResultVO calculateRoute(RouteQueryDTO query);

    /**
     * 根据订单ID计算运输路线
     * <p>
     * 从订单中获取关联的固废存放位置和处置企业地址，
     * 自动计算运输路线并回填到订单记录中。
     *
     * @param orderId 处置订单ID
     * @return 路线计算结果
     * @throws RuntimeException 如果订单不存在
     */
    RouteResultVO calculateRouteByOrder(Long orderId);
}
