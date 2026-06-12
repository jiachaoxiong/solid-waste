package com.gkzy.solidwaste.transport.controller;

import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.transport.dto.RouteQueryDTO;
import com.gkzy.solidwaste.transport.dto.RouteResultVO;
import com.gkzy.solidwaste.transport.service.RouteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 运输路线控制器
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RouteController {

    private final RouteService routeService;

    /** 计算运输路线（Redis缓存加速） */
    @GetMapping("/disposer/route/calculate")
    public Result<RouteResultVO> calculateRoute(@Valid RouteQueryDTO query) {
        RouteResultVO result = routeService.calculateRoute(query);
        return Result.ok(result.getFromCache() ? "路线来自缓存" : "路线计算完成", result);
    }

    /** 根据订单ID计算运输路线 */
    @GetMapping("/disposer/route/order/{orderId}")
    public Result<RouteResultVO> calculateByOrder(@PathVariable Long orderId) {
        return Result.ok(routeService.calculateRouteByOrder(orderId));
    }
}
