package com.gkzy.solidwaste.disposal.service;

import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.disposal.dto.DisposalOrderVO;
import com.gkzy.solidwaste.disposal.dto.DisposalPlanDTO;
import com.gkzy.solidwaste.disposal.dto.MarketQueryDTO;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;

/**
 * 处置业务服务接口 ★ 核心模块
 *
 * 职责：
 * 1. 处置企业浏览固废市场（固废信息+企业信息复杂关联查询，索引优化+SQL重构）
 * 2. 提交处置方案（生成处置订单）
 * 3. 管理处置订单（状态跟踪、处置进度上报）
 * 4. 利用Redis缓存高频数据（企业信息、分类目录）
 */
public interface DisposalService {

    /** 浏览固废市场 —— 多维度筛选 */
    PageResult<WasteDetailVO> browseMarket(MarketQueryDTO query);

    /** 提交处置方案（创建订单） */
    DisposalOrderVO submitPlan(Long disposerId, DisposalPlanDTO dto);

    /** 查询处置企业的订单列表 */
    PageResult<DisposalOrderVO> queryOrders(Long disposerId, Integer status, Integer page, Integer size);

    /** 查询产生企业的订单列表 */
    PageResult<DisposalOrderVO> queryProducerOrders(Long producerId, Integer status, Integer page, Integer size);

    /** 查看订单详情 */
    DisposalOrderVO getOrderDetail(Long orderId);

    /** 更新处置进度 */
    void updateProgress(Long orderId, Integer status, Long userId);

    /** 产生企业确认处置方案 */
    void confirmOrder(Long orderId, Long producerId);

    /** 产生企业确认处置完成并评价 */
    void completeOrder(Long orderId, Long producerId, Integer rating, String remark);

    /** 取消订单 */
    void cancelOrder(Long orderId, Long userId);
}
