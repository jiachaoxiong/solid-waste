package com.gkzy.solidwaste.transport.service;

import com.gkzy.solidwaste.transport.dto.RouteQueryDTO;
import com.gkzy.solidwaste.transport.dto.RouteResultVO;

/**
 * 运输路线服务接口
 */
public interface RouteService {

    /** 计算运输路线（优先Redis缓存） */
    RouteResultVO calculateRoute(RouteQueryDTO query);

    /** 根据订单ID计算运输路线 */
    RouteResultVO calculateRouteByOrder(Long orderId);
}
