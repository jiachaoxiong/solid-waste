package com.gkzy.solidwaste.disposal.controller;

import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.disposal.dto.DisposalOrderVO;
import com.gkzy.solidwaste.disposal.service.DisposalService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 产生企业端的订单管理
 */
@RestController
@RequestMapping("/api/producer/order")
@RequiredArgsConstructor
public class ProducerOrderController {

    private final DisposalService disposalService;

    /** 查询产生企业的订单列表 */
    @GetMapping("/list")
    public Result<PageResult<DisposalOrderVO>> orderList(
            @RequestParam Long producerId,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(disposalService.queryProducerOrders(producerId, status, page, size));
    }

    /** 确认处置方案 */
    @PutMapping("/{orderId}/confirm")
    public Result<Void> confirm(@PathVariable Long orderId, @RequestParam Long producerId) {
        disposalService.confirmOrder(orderId, producerId);
        return Result.ok("订单已确认", null);
    }

    /** 确认完成并评价 */
    @PutMapping("/{orderId}/complete")
    public Result<Void> complete(
            @PathVariable Long orderId,
            @RequestParam Long producerId,
            @RequestParam(required = false) Integer rating,
            @RequestParam(required = false) String remark) {
        disposalService.completeOrder(orderId, producerId, rating, remark);
        return Result.ok("订单已完成", null);
    }
}
