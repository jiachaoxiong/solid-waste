package com.gkzy.solidwaste.transport.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 路线查询DTO
 */
@Data
public class RouteQueryDTO {

    @NotNull(message = "起点经度不能为空")
    private BigDecimal originLng;

    @NotNull(message = "起点纬度不能为空")
    private BigDecimal originLat;

    @NotNull(message = "终点经度不能为空")
    private BigDecimal destLng;

    @NotNull(message = "终点纬度不能为空")
    private BigDecimal destLat;

    /** 起点地址 */
    private String originAddr;

    /** 终点地址 */
    private String destAddr;
}
