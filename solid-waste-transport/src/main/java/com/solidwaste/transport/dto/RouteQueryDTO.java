package com.solidwaste.transport.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 路线查询DTO
 * <p>
 * 描述一次「起点 → 终点」的运输路线计算请求：承载运输路线计算所需的起终点坐标与可读地址，
 * 作为 {@code RouteService#calculateRoute} 的入参。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li><b>坐标系</b>：统一使用 WGS-84 经纬度（GPS 原始坐标），与 {@code t_waste_info}、
 *       {@code t_disposer_enterprise} 中存储的坐标保持同一坐标系；
 *       若混入 GCJ-02（火星坐标）会引入百米级的位置偏差。</li>
 *   <li><b>取值范围</b>：经度 -180 ~ 180，纬度 -90 ~ 90。现有注解只校验非空，
 *       <b>不校验数值范围</b>，越界坐标会被 Haversine 公式静默算出一个错误的距离。</li>
 *   <li><b>坐标精度会影响缓存命中</b>：{@code BigDecimal} 的小数位数（scale）会原样拼进
 *       Redis 缓存 Key，{@code 116.40} 与 {@code 116.4000} 属于两条不同的缓存键。
 *       调用方应保持统一的坐标精度，否则缓存命中率会明显下降。</li>
 *   <li>地址字段仅用于展示与落库，不参与距离计算；为空时服务层会用坐标兜底生成描述文案。</li>
 * </ul>
 * <p>
 * <b>注意</b>：这里的 {@code @NotNull} 只在 Controller 入参标注 {@code @Valid} 时生效；
 * {@code RouteServiceImpl#calculateRouteByOrder} 是内部直接 {@code new} 出来的实例，
 * 不会触发 Bean Validation，坐标字段仍可能为 null。
 */
@Data
public class RouteQueryDTO {

    /**
     * 起点经度（WGS-84）—— 必填，取值范围 -180 ~ 180，正数表示东经。
     * <p>
     * 注意：该值直接参与 Redis 缓存 Key 的拼接，同一地点请始终使用相同的小数位数。
     */
    @NotNull(message = "起点经度不能为空")
    private BigDecimal originLng;

    /**
     * 起点纬度（WGS-84）—— 必填，取值范围 -90 ~ 90，正数表示北纬。
     * <p>
     * 注意：纬度是 Haversine 公式中 {@code cos(lat)} 的入参，取值越界会算出无意义的结果。
     */
    @NotNull(message = "起点纬度不能为空")
    private BigDecimal originLat;

    /**
     * 终点经度（WGS-84）—— 必填，取值范围 -180 ~ 180，通常为处置企业的坐标。
     */
    @NotNull(message = "终点经度不能为空")
    private BigDecimal destLng;

    /**
     * 终点纬度（WGS-84）—— 必填，取值范围 -90 ~ 90，通常为处置企业的坐标。
     */
    @NotNull(message = "终点纬度不能为空")
    private BigDecimal destLat;

    /** 起点地址 */
    private String originAddr;

    /** 终点地址 */
    private String destAddr;
}
