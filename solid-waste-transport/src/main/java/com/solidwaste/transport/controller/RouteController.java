package com.solidwaste.transport.controller;

import com.solidwaste.common.Result;
import com.solidwaste.transport.dto.RouteQueryDTO;
import com.solidwaste.transport.dto.RouteResultVO;
import com.solidwaste.transport.service.RouteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 运输路线控制器
 * <p>
 * 提供固废运输路线的计算和查询接口，基于GIS坐标使用Haversine公式计算两点距离。
 * 路线数据通过Redis缓存加速，缓存有效期24小时，避免重复计算。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api")
@PreAuthorize("hasRole('DISPOSER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class RouteController {

    private final RouteService routeService;

    /**
     * 计算运输路线（Redis缓存加速）
     * <p>
     * 根据起点和终点的经纬度坐标，使用Haversine公式计算球面距离，
     * 并估算运输时间和成本。优先从Redis缓存获取结果。
     *
     * @param query 路线查询参数，包含起点和终点的经纬度及地址
     * @return 路线计算结果，包含距离(km)、预估时间和成本
     */
    @GetMapping("/disposer/route/calculate")
    public Result<RouteResultVO> calculateRoute(@Valid RouteQueryDTO query) {
        RouteResultVO result = routeService.calculateRoute(query);
        // 根据是否命中缓存返回不同提示消息
        return Result.ok(result.getFromCache() ? "路线来自缓存" : "路线计算完成", result);
    }

    /**
     * 根据订单ID计算运输路线
     * <p>
     * 自动从订单关联的固废存放位置和处置企业地址获取起终点坐标，
     * 计算完成后将路线信息回填到订单。
     *
     * @param orderId 处置订单ID（路径参数）
     * @return 路线计算结果，包含距离、时间和成本
     */
    @GetMapping("/disposer/route/order/{orderId}")
    public Result<RouteResultVO> calculateByOrder(@PathVariable Long orderId) {
        return Result.ok(routeService.calculateRouteByOrder(orderId));
    }
}
