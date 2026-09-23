package com.solidwaste.transport.service;

import com.solidwaste.transport.dto.RouteQueryDTO;
import com.solidwaste.transport.dto.RouteResultVO;

/**
 * 运输路线服务接口
 * <p>
 * 负责固废运输路线的计算，使用Haversine公式计算球面距离，
 * 并结合Redis缓存提高查询效率，避免重复调用GIS计算。
 * <p>
 * <b>实现约定（调用方需知）</b>
 * <ul>
 *   <li>缓存 Key 形如 {@code route:{起点经度}:{起点纬度}:{终点经度}:{终点纬度}}，TTL 24 小时。</li>
 *   <li>距离为 Haversine 球面直线距离（非道路实际里程）；时间按 60km/h、成本按 8 元/公里估算。</li>
 *   <li>只有缓存未命中时才会向 {@code t_transport_route} 落库。</li>
 * </ul>
 * <p>
 * <b>注意</b>：实现类不对入参坐标做非空/范围校验，异常会直接向上抛出，
 * 由全局异常处理器统一转换为错误响应，调用方不要依赖本接口返回 null 表示失败。
 *
 * @author solid-waste
 */
public interface RouteService {

    /**
     * 计算运输路线（优先Redis缓存）
     * <p>
     * 根据起终点经纬度计算球面距离，估算时间和成本。
     * 优先从Redis缓存获取，缓存未命中则计算后写入缓存（TTL=24小时）。
     * <p>
     * <b>注意</b>：本方法不做坐标非空校验，四舍五入与落库逻辑也都在实现层完成；
     * 命中缓存时返回对象的 {@code fromCache} 为 true，且不会再写数据库。
     *
     * @param query 路线查询参数，包含起终点坐标和地址
     * @return 路线结果VO，含距离、预估时间、预估成本和是否命中缓存标识
     * @throws NullPointerException 当起终点坐标任一为 null —— 内部会直接调用
     *         {@code BigDecimal#doubleValue()}，调用前须自行保证坐标已录入
     * @throws org.springframework.dao.DataAccessException Redis 或 MySQL 不可用时由 Spring 抛出，
     *         本层不做包装，直接向上抛给全局异常处理器
     */
    RouteResultVO calculateRoute(RouteQueryDTO query);

    /**
     * 根据订单ID计算运输路线
     * <p>
     * 从订单中获取关联的固废存放位置和处置企业地址，
     * 自动计算运输路线并回填到订单记录中。
     * <p>
     * <b>注意</b>：若固废未维护坐标、或处置企业未维护坐标，构造出的查询参数中相应字段为 null，
     * 会在计算阶段抛出 {@link NullPointerException}；此外回填订单时是对整个订单实体做
     * {@code updateById}，会一并刷新 {@code updateTime} 与 {@code updatedBy} 审计字段。
     *
     * @param orderId 处置订单ID
     * @return 路线计算结果
     * @throws RuntimeException 如果订单不存在
     * @throws NullPointerException 订单关联的固废或处置企业缺少经纬度坐标
     */
    RouteResultVO calculateRouteByOrder(Long orderId);
}
