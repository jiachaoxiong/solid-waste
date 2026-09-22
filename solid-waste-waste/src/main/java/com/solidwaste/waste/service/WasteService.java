package com.solidwaste.waste.service;

import com.solidwaste.common.PageResult;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.dto.WastePublishDTO;
import com.solidwaste.waste.dto.WasteQueryDTO;
import com.solidwaste.waste.entity.WasteInfo;

/**
 * 固废信息服务接口
 * <p>
 * 定义固废信息的核心业务操作，包括：
 * <ul>
 *   <li>固废生命周期管理：发布、修改、下架</li>
 *   <li>多维筛选查询：支持按名称、分类、城市、危害等级等条件筛选</li>
 *   <li>关联数据填充：自动关联产生企业信息和分类信息</li>
 * </ul>
 *
 * @author solid-waste
 */
public interface WasteService {

    /**
     * 产生企业发布固废信息
     * <p>
     * 将固废信息发布到平台，自动设置状态为「待处置」并记录发布时间。
     *
     * @param producerId 产生企业ID
     * @param dto        固废发布请求，包含名称、分类、数量、存放位置等
     */
    void publish(Long producerId, WastePublishDTO dto);

    /**
     * 产生企业修改固废信息
     * <p>
     * 仅允许修改<b>本企业发布</b>且尚未被处置企业接单的固废。
     *
     * @param wasteId        固废信息ID
     * @param producerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @param dto            修改后的固废信息
     * @throws BusinessException 如果固废信息不存在或无权操作
     */
    void update(Long wasteId, Long producerUserId, WastePublishDTO dto);

    /**
     * 产生企业下架固废信息
     * <p>
     * 将固废状态设为「已下架」，下架后不在公开市场展示。仅允许下架本企业的固废。
     *
     * @param wasteId        固废信息ID
     * @param producerUserId 当前登录用户ID（归属校验，由 JWT 提供）
     * @throws BusinessException 如果固废信息不存在或无权操作
     */
    void offline(Long wasteId, Long producerUserId);

    /**
     * 分页查询固废列表（多维筛选）
     * <p>
     * 支持按固废名称关键字、分类、危害等级、城市等多维度组合筛选。
     * 查询结果自动关联填充产生企业信息（名称、地址、电话）和分类名称。
     * 利用数据库索引（idx_status, idx_category, idx_publish_time）优化查询性能。
     *
     * @param query 查询条件，包含分页参数和筛选条件
     * @return 分页结果，包含WasteDetailVO（含企业和分类信息）
     */
    PageResult<WasteDetailVO> queryList(WasteQueryDTO query);

    /**
     * 查询固废详情
     * <p>
     * 根据固废ID获取完整信息，自动填充关联的产生企业名称、分类名称、所在城市等。
     *
     * @param wasteId 固废信息ID
     * @return 固废详情VO
     * @throws BusinessException 如果固废信息不存在
     */
    WasteDetailVO getDetail(Long wasteId);

    /**
     * 查询指定产生企业的固废列表
     * <p>
     * 分页查询，排除已下架的固废，按发布时间倒序排列。
     *
     * @param producerId 产生企业ID
     * @param page       当前页码
     * @param size       每页大小
     * @return 分页结果，包含WasteInfo列表
     */
    PageResult<WasteInfo> queryByProducer(Long producerId, Integer page, Integer size);
}
