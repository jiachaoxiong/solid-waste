package com.solidwaste.disposal.controller;

import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.disposal.dto.DisposalOrderVO;
import com.solidwaste.disposal.service.DisposalService;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 产生企业端的订单管理控制器
 * <p>
 * 产生企业通过此控制器管理来自处置企业的处置方案：
 * <ul>
 *   <li>查看收到的处置方案（订单列表）</li>
 *   <li>确认处置方案（接受报价）</li>
 *   <li>确认处置完成并评价</li>
 * </ul>
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/producer/order")
@PreAuthorize("hasRole('PRODUCER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class ProducerOrderController {

    private final DisposalService disposalService;

    /**
     * 产生企业服务 —— 用于把 JWT 中的 userId 解析为产生企业ID
     */
    private final ProducerEnterpriseService producerEnterpriseService;

    /**
     * 解析当前登录用户绑定的产生企业ID
     * <p>
     * t_disposal_order.producer_id 存的是<b>企业ID</b>，而 JWT 中只有 userId，必须转换；
     * 转换基于服务端解析出的身份，客户端无法伪造。
     *
     * @return 当前登录用户对应的产生企业ID
     */
    private Long currentProducerEnterpriseId() {
        return producerEnterpriseService.getCurrentEnterprise(CurrentUserUtil.getUserId()).getId();
    }

    /**
     * 查询产生企业的订单列表
     * <p>
     * 产生企业查看所有处置企业提交的处置方案，支持按状态筛选。
     *
     * @param status 订单状态筛选（可选），null表示全部
     * @param page   当前页码，默认第1页
     * @param size   每页大小，默认10条（上限 {@link PageUtils#MAX_SIZE}）
     * @return 分页结果，订单VO包含处置企业名称和固废名称
     */
    @GetMapping("/list")
    public Result<PageResult<DisposalOrderVO>> orderList(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(disposalService.queryProducerOrders(currentProducerEnterpriseId(), status,
                PageUtils.normalizePage(page), PageUtils.normalizeSize(size)));
    }

    /**
     * 产生企业确认处置方案
     * <p>
     * 只有「待确认」状态的订单可以确认。确认后订单状态变为「已确认」。
     *
     * @param orderId 订单ID（路径参数）
     * @return 操作结果
     */
    @PutMapping("/{orderId}/confirm")
    public Result<Void> confirm(@PathVariable Long orderId) {
        disposalService.confirmOrder(orderId, currentProducerEnterpriseId());
        return Result.ok("订单已确认", null);
    }

    /**
     * 产生企业确认处置完成并评价
     * <p>
     * 处置完成后由产生企业确认，可附加评分(1-5星)和评价备注。
     * 确认后订单状态变为「已完成」，关联固废状态变为「已处置」。
     *
     * @param orderId 订单ID（路径参数）
     * @param rating  评分（可选），1-5星
     * @param remark  评价备注（可选）
     * @return 操作结果
     */
    @PutMapping("/{orderId}/complete")
    public Result<Void> complete(
            @PathVariable Long orderId,
            @RequestParam(required = false) Integer rating,
            @RequestParam(required = false) String remark) {
        disposalService.completeOrder(orderId, currentProducerEnterpriseId(), rating, remark);
        return Result.ok("订单已完成", null);
    }
}
