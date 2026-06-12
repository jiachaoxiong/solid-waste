package com.gkzy.solidwaste.disposal.controller;

import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.disposal.dto.DisposalOrderVO;
import com.gkzy.solidwaste.disposal.dto.DisposalPlanDTO;
import com.gkzy.solidwaste.disposal.dto.MarketQueryDTO;
import com.gkzy.solidwaste.disposal.service.DisposalService;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 处置业务控制器 ★★★ 核心控制器
 *
 * 对应简历中负责的处置板块功能：
 * - 固废企业信息管理
 * - 固废信息的管理
 * - 运输路线获取（通过Redis缓存加速）
 */
@RestController
@RequestMapping("/api/disposer")
@RequiredArgsConstructor
public class DisposalController {

    private final DisposalService disposalService;

    /** 浏览固废市场（多维筛选） */
    @GetMapping("/waste/market")
    public Result<PageResult<WasteDetailVO>> browseMarket(@Valid MarketQueryDTO query) {
        return Result.ok(disposalService.browseMarket(query));
    }

    /** 提交处置方案 */
    @PostMapping("/plan/submit")
    public Result<DisposalOrderVO> submitPlan(@RequestParam Long disposerId, @Valid @RequestBody DisposalPlanDTO dto) {
        DisposalOrderVO order = disposalService.submitPlan(disposerId, dto);
        return Result.ok("处置方案提交成功", order);
    }

    /** 查询处置订单列表 */
    @GetMapping("/order/list")
    public Result<PageResult<DisposalOrderVO>> orderList(
            @RequestParam Long disposerId,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(disposalService.queryOrders(disposerId, status, page, size));
    }

    /** 查看订单详情 */
    @GetMapping("/order/{orderId}")
    public Result<DisposalOrderVO> orderDetail(@PathVariable Long orderId) {
        return Result.ok(disposalService.getOrderDetail(orderId));
    }

    /** 更新处置进度 */
    @PutMapping("/order/{orderId}/progress")
    public Result<Void> updateProgress(
            @PathVariable Long orderId,
            @RequestParam Integer status,
            @RequestParam Long userId) {
        disposalService.updateProgress(orderId, status, userId);
        return Result.ok("处置进度更新成功", null);
    }

    /** 取消订单 */
    @PutMapping("/order/{orderId}/cancel")
    public Result<Void> cancelOrder(@PathVariable Long orderId, @RequestParam Long userId) {
        disposalService.cancelOrder(orderId, userId);
        return Result.ok("订单已取消", null);
    }
}
