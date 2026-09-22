package com.solidwaste.disposal.service;

import com.solidwaste.common.PageResult;
import com.solidwaste.disposal.dto.DisposalOrderVO;
import com.solidwaste.disposal.dto.DisposalPlanDTO;
import com.solidwaste.disposal.dto.MarketQueryDTO;
import com.solidwaste.waste.dto.WasteDetailVO;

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

    /**
     * 浏览固废市场 —— 多维度筛选
     * <p>
     * 处置企业浏览可接单的固废信息，支持按分类、关键词、城市、危害等级等多维度筛选。
     *
     * @param query 市场查询条件
     * @return 分页结果，含固废详情和企业信息
     */
    PageResult<WasteDetailVO> browseMarket(MarketQueryDTO query);

    /**
     * 提交处置方案（创建订单）
     * <p>
     * 处置企业针对指定固废提交处置方案，生成处置订单并更新固废状态。
     *
     * @param disposerId 处置企业用户ID
     * @param dto        处置方案，含处置方式、报价、约定处置量
     * @return 生成的订单VO（含订单编号）
     * @throws BusinessException 如果固废已失效或被接单
     */
    DisposalOrderVO submitPlan(Long disposerId, DisposalPlanDTO dto);

    /**
     * 查询处置企业的订单列表
     *
     * @param disposerId 处置企业用户ID
     * @param status     订单状态筛选（可选）
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果
     */
    PageResult<DisposalOrderVO> queryOrders(Long disposerId, Integer status, Integer page, Integer size);

    /**
     * 查询产生企业的订单列表
     *
     * @param producerId 产生企业ID
     * @param status     订单状态筛选（可选）
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果
     */
    PageResult<DisposalOrderVO> queryProducerOrders(Long producerId, Integer status, Integer page, Integer size);

    /**
     * 查看订单详情
     * <p>
     * 返回订单完整信息，包含关联的固废名称和双方企业名称。
     * <p>
     * 只有该订单的产废方或处置方本人可以查看，防止按订单ID遍历他人交易数据。
     *
     * @param orderId       订单ID
     * @param currentUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @return 订单详情VO
     * @throws BusinessException 如果订单不存在或无权查看
     */
    DisposalOrderVO getOrderDetail(Long orderId, Long currentUserId);

    /**
     * 更新处置进度
     * <p>
     * 处置企业更新订单状态，完成时自动更新固废状态。
     *
     * @param orderId 订单ID
     * @param status  新状态码
     * @param userId  操作人用户ID（权限校验）
     * @throws BusinessException 如果订单不存在或无权限
     */
    void updateProgress(Long orderId, Integer status, Long userId);

    /**
     * 产生企业确认处置方案
     * <p>
     * 仅「待确认」状态可操作，确认后状态变为「已确认」。
     *
     * @param orderId    订单ID
     * @param producerId 产生企业ID（权限校验）
     * @throws BusinessException 如果订单状态不正确或无权限
     */
    void confirmOrder(Long orderId, Long producerId);

    /**
     * 产生企业确认处置完成并评价
     * <p>
     * 处置完成后由产生企业确认，可附带评分和评价。同时更新固废状态为「已处置」。
     *
     * @param orderId    订单ID
     * @param producerId 产生企业ID（权限校验）
     * @param rating     评分1-5星（可选）
     * @param remark     评价备注（可选）
     * @throws BusinessException 如果无权限操作
     */
    void completeOrder(Long orderId, Long producerId, Integer rating, String remark);

    /**
     * 取消订单
     * <p>
     * 仅「待确认」状态可取消，取消后恢复固废状态为「待处置」。
     *
     * @param orderId 订单ID
     * @param userId  操作人用户ID（权限校验）
     * @throws BusinessException 如果订单不存在或状态不可取消
     */
    void cancelOrder(Long orderId, Long userId);
}
