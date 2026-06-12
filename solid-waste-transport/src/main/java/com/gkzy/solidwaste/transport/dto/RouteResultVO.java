package com.gkzy.solidwaste.transport.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 路线计算结果VO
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
