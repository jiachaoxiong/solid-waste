package com.gkzy.solidwaste.transport.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 运输路线实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_transport_route")
public class TransportRoute extends BaseEntity {

    /** 起点地址 */
    private String originAddr;

    /** 起点经度 */
    private BigDecimal originLng;

    /** 起点纬度 */
    private BigDecimal originLat;

    /** 终点地址 */
    private String destAddr;

    /** 终点经度 */
    private BigDecimal destLng;

    /** 终点纬度 */
    private BigDecimal destLat;

    /** 距离(公里) */
    private BigDecimal distanceKm;

    /** 预估耗时(小时) */
    private BigDecimal estimatedHours;

    /** 路线详情(JSON) */
    private String routeDetail;
}
