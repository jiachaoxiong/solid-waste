package com.solidwaste.transport.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 路线计算结果VO
 * <p>
 * <b>职责</b>：作为运输路线计算的出参返回给前端，同时兼任 Redis 缓存值的序列化载体
 * （服务层用 {@code JSONUtil} 直接序列化本类后写入 Redis），
 * 因此<b>字段结构必须保持稳定</b>：随意改名或删字段会导致存量缓存反序列化后丢值。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>{@code distanceKm} / {@code estimatedHours} / {@code estimatedCost} 三者由服务层
 *       统一四舍五入保留 2 位小数后写入。</li>
 *   <li>{@code distanceKm} 是 Haversine 球面直线距离，<b>不是</b>实际道路里程，
 *       不含道路绕行系数，通常小于真实行驶里程。</li>
 *   <li>{@code estimatedHours} 按「距离 ÷ 60km/h」估算；
 *       {@code estimatedCost} 按「距离 × 8 元/公里」估算。二者均为量级参考值，
 *       不可直接作为结算依据。</li>
 *   <li>{@code fromCache} 只用于给前端区分「本次结果来自缓存」还是「本次实时计算」，
 *       不参与任何业务判断；从缓存反序列化后会被强制置为 true。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code routeDetail} 在当前实现里恒为 null ——
 * 明细 JSON 是直接写到 {@code TransportRoute.routeDetail} 列中的，
 * 而构建本 VO 时并未回填该字段，前端不要依赖它。
 */
@Data
public class RouteResultVO {

    /** 距离(公里) */
    private Double distanceKm;

    /** 预估耗时(小时) */
    private Double estimatedHours;

    /** 预估运输成本(元) */
    private Double estimatedCost;

    /** 路线详情 */
    private String routeDetail;

    /** 是否来自缓存 */
    private Boolean fromCache;
}
