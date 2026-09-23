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
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>统一前缀 {@code /api}；两个接口都挂在 {@code /disposer/} 路径下，只面向处置企业角色。</li>
 *   <li>类级 {@code @PreAuthorize("hasRole('DISPOSER')")} 属于方法级安全，
 *       与 URL 级规则形成双重保障，避免路径重构后权限被静默降级；
 *       越权时由全局异常处理器转换为 403，而不是误导性的 500。</li>
 *   <li>两个接口都是 GET + 查询参数绑定（不是 JSON 请求体），参数由 Spring 自动绑定到 DTO。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本类只做参数接收与响应包装，不包含任何业务判断；
 * 距离、成本与缓存读写全部由 {@code RouteService} 负责。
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
     * <p>
     * <b>注意</b>：入参以查询串形式传递（经纬度拼在 URL 上），四个坐标参数必须齐全，
     * 否则 {@code @Valid} 校验失败、由全局异常处理器统一返回 400 参数错误；
     * 返回消息会区分「路线来自缓存」与「路线计算完成」，前端可据此做不同提示。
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
     * <p>
     * <b>注意</b>：订单不存在时服务层抛出的是 RuntimeException，以及订单关联的固废/处置企业
     * 缺少经纬度时抛出的空指针异常，都会被兜底处理器包装为 500 响应 ——
     * 排查该接口的 500 报错时，优先确认订单两侧的坐标是否已录入。
     *
     * @param orderId 处置订单ID（路径参数）
     * @return 路线计算结果，包含距离、时间和成本
     */
    @GetMapping("/disposer/route/order/{orderId}")
    public Result<RouteResultVO> calculateByOrder(@PathVariable Long orderId) {
        return Result.ok(routeService.calculateRouteByOrder(orderId));
    }
}
