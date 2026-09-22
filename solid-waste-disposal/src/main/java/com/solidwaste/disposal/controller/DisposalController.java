package com.solidwaste.disposal.controller;

import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.disposal.dto.DisposalOrderVO;
import com.solidwaste.disposal.dto.DisposalPlanDTO;
import com.solidwaste.disposal.dto.MarketQueryDTO;
import com.solidwaste.disposal.service.DisposalService;
import com.solidwaste.waste.dto.WasteDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 处置业务控制器 ★★★ 核心控制器
 * <p>
 * 对应简历中负责的处置板块功能：
 * <ul>
 *   <li>固废企业信息管理</li>
 *   <li>固废信息的管理</li>
 *   <li>运输路线获取（通过Redis缓存加速）</li>
 * </ul>
 *
 * 处置企业侧的核心接口，包括浏览固废市场、提交处置方案、管理订单状态。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/disposer")
@PreAuthorize("hasRole('DISPOSER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class DisposalController {

    private final DisposalService disposalService;

    /**
     * 处置企业浏览固废市场
     * <p>
     * 多维筛选可处置的固废信息，支持按名称关键字、分类、城市、危害等级、数量范围筛选。
     * 仅显示状态为「待处置」的固废。
     *
     * @param query 市场查询条件，包含分页参数和筛选条件
     * @return 分页结果，包含固废详情（含企业名称和分类名称）
     */
    @GetMapping("/waste/market")
    public Result<PageResult<WasteDetailVO>> browseMarket(@Valid MarketQueryDTO query) {
        // 分页参数统一归一化，避免 size 过大拖垮查询
        query.setPage(PageUtils.normalizePage(query.getPage()));
        query.setSize(PageUtils.normalizeSize(query.getSize()));
        return Result.ok(disposalService.browseMarket(query));
    }

    /**
     * 处置企业提交处置方案
     * <p>
     * 处置企业针对某个固废信息提交处置方案，生成处置订单。
     * 提交后固废状态自动从「待处置」变为「处置中」。
     * 身份取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 disposerId</b>。
     *
     * @param dto 处置方案，包含处置方式、方案内容、报价、约定处置量
     * @return 生成的处置订单VO
     */
    @PostMapping("/plan/submit")
    public Result<DisposalOrderVO> submitPlan(@Valid @RequestBody DisposalPlanDTO dto) {
        DisposalOrderVO order = disposalService.submitPlan(CurrentUserUtil.getUserId(), dto);
        return Result.ok("处置方案提交成功", order);
    }

    /**
     * 查询处置企业的订单列表
     * <p>
     * 支持按订单状态筛选，按创建时间倒序排列。
     *
     * @param status 订单状态筛选条件（可选），null表示全部
     * @param page   当前页码，默认第1页
     * @param size   每页大小，默认10条
     * @return 分页结果，订单VO包含固废名称、产生企业名称
     */
    @GetMapping("/order/list")
    public Result<PageResult<DisposalOrderVO>> orderList(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(disposalService.queryOrders(CurrentUserUtil.getUserId(), status,
                PageUtils.normalizePage(page), PageUtils.normalizeSize(size)));
    }

    /**
     * 查看订单详情
     * <p>
     * 包含订单基本信息及关联的固废名称、企业名称等。
     * 仅订单的产废方或处置方本人可查看（服务层校验归属）。
     *
     * @param orderId 订单ID（路径参数）
     * @return 订单详情VO
     */
    @GetMapping("/order/{orderId}")
    public Result<DisposalOrderVO> orderDetail(@PathVariable Long orderId) {
        return Result.ok(disposalService.getOrderDetail(orderId, CurrentUserUtil.getUserId()));
    }

    /**
     * 处置企业更新处置进度
     * <p>
     * 处置过程中更新订单状态（如确认→运输中→处置中→已完成）。
     * 当状态更新为「已完成」时，自动将关联固废状态更新为「已处置」。
     *
     * @param orderId 订单ID（路径参数）
     * @param status  新状态码
     * @return 操作结果
     */
    @PutMapping("/order/{orderId}/progress")
    public Result<Void> updateProgress(
            @PathVariable Long orderId,
            @RequestParam Integer status) {
        disposalService.updateProgress(orderId, status, CurrentUserUtil.getUserId());
        return Result.ok("处置进度更新成功", null);
    }

    /**
     * 取消订单
     * <p>
     * 仅「待确认」状态的订单可取消。取消后固废状态恢复为「待处置」。
     * 操作人身份取自 JWT，服务层校验订单归属。
     *
     * @param orderId 订单ID（路径参数）
     * @return 操作结果
     */
    @PutMapping("/order/{orderId}/cancel")
    public Result<Void> cancelOrder(@PathVariable Long orderId) {
        disposalService.cancelOrder(orderId, CurrentUserUtil.getUserId());
        return Result.ok("订单已取消", null);
    }
}
