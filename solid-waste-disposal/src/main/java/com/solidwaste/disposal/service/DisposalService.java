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
 * <p>
 * <b>身份约定（最易踩坑处）</b>：本接口的方法参数命名并不统一，含义必须按下列规则区分：
 * <ul>
 *   <li>{@code disposerId} / {@code userId}（submitPlan、queryOrders、updateProgress、cancelOrder）——
 *       实际都是<b>当前登录用户ID（userId，来自 JWT）</b>，实现类内部再换算为企业ID；</li>
 *   <li>{@code producerId}（queryProducerOrders、confirmOrder、completeOrder）——
 *       是<b>产生企业ID（企业表主键）</b>，由 Controller 侧提前解析好传入。</li>
 * </ul>
 * 订单表 t_disposal_order 的 producer_id / disposer_id 存的都是企业ID，
 * 因此前者需要先转换、后者可直接比较，两者绝不能混用。
 * <p>
 * <b>订单状态流转</b>：1待确认 → 2已确认 → 3运输中 → 4处置中 → 5已完成，6已取消。
 * 订单完成时会把关联固废置为「已处置(3)」，取消时恢复为「待处置(1)」。
 * <p>
 * <b>注意</b>：接口只约定语义，越权校验与并发控制均由实现类负责，
 * 调用方不要绕过实现类自行拼装权限判断，也不要假定「查得到」就代表「有权限」。
 */
public interface DisposalService {

    /**
     * 浏览固废市场 —— 多维度筛选
     * <p>
     * 处置企业浏览可接单的固废信息，支持按分类、关键词、城市、危害等级等多维度筛选。
     *
     * <p>
     * 注意：结果中只会出现状态为「待处置」的固废；城市筛选走的是「先查产生企业、再按企业ID过滤固废」，
     * 若该城市下没有任何产生企业，会直接返回空页，而不会退化成全量查询。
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
     * <p>
     * 注意：这是本模块唯一涉及并发写入的操作 —— 通过「条件更新」原子抢占固废
     * （仅当固废仍为「待处置」时才置为「处置中」），抢不到就会抛异常，不会产生脏订单。
     * 因此调用方无需自己加锁，但要把 BusinessException 原样透出给用户提示。
     *
     * @param disposerId 处置企业用户ID
     * @param dto        处置方案，含处置方式、报价、约定处置量
     * @return 生成的订单VO（含订单编号）
     * @throws BusinessException 如果固废已失效或被接单
     * @throws BusinessException 如果当前用户尚未完善处置企业信息（企业记录不存在）
     */
    DisposalOrderVO submitPlan(Long disposerId, DisposalPlanDTO dto);

    /**
     * 查询处置企业的订单列表
     *
     * <p>
     * 注意：参数名虽叫 disposerId，语义其实是<b>用户ID</b>，实现类会先换算成企业ID；
     * 若该用户还没有企业记录，实现类返回空页而<b>不抛异常</b>（与 submitPlan 的行为不同）。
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
     * <p>
     * 注意：这里的 producerId 是<b>企业ID</b>（不是用户ID），与 queryOrders 的入参语义恰好相反，
     * 调用前必须先由 Controller 用企业服务把 userId 解析成企业ID。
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
     * <p>
     * 注意：实现类<b>只校验「这张订单属于当前处置企业」，不校验状态流转顺序</b>——
     * 传入任何状态码都会被原样落库（包括跳过中间状态、甚至改成「已取消」）。
     * 前端需保证按 已确认→运输中→处置中→已完成 的顺序提交。
     * <p>
     * 注意：status = 5（已完成）时会同时刷新 completeTime 并把关联固废置为「已处置(3)」，
     * 该副作用与订单状态更新在同一个事务内。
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
     * <p>
     * 注意：实现类只校验<b>处置企业一侧</b>的归属，因此当前只有提交方案的处置企业能取消订单，
     * 产废方调用会被判为无权操作；订单一旦进入「已确认」及之后的状态也不可再取消。
     *
     * @param orderId 订单ID
     * @param userId  操作人用户ID（权限校验）
     * @throws BusinessException 如果订单不存在或状态不可取消
     * @throws BusinessException 如果当前用户不是该订单的处置方（403）
     */
    void cancelOrder(Long orderId, Long userId);
}
