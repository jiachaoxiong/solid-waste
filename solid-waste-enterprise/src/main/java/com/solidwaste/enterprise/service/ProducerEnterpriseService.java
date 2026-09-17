package com.solidwaste.enterprise.service;

import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;

/**
 * 产生企业服务接口 —— 产生企业端核心业务逻辑
 * <p>
 * 定义产生企业信息的查询和更新操作。
 * 产生企业是固废的源头（如工厂、建筑工地），可以在平台上发布固废信息。
 *
 * @see com.solidwaste.enterprise.service.impl.ProducerEnterpriseServiceImpl 具体实现
 */
public interface ProducerEnterpriseService {

    /**
     * 获取当前登录用户关联的产生企业信息
     *
     * @param userId 用户ID
     * @return 产生企业完整信息
     * @throws com.solidwaste.common.BusinessException 当企业信息未完善时
     */
    ProducerEnterprise getCurrentEnterprise(Long userId);

    /**
     * 更新产生企业信息（新增或修改）
     * <p>
     * 修改后将审核状态重置为待审核(0)，需要管理员重新审核。
     *
     * @param userId 用户ID
     * @param dto    企业信息 DTO
     */
    void updateEnterprise(Long userId, ProducerEnterpriseDTO dto);

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 适用于平台其他用户查看产生企业的基本信息和行业类型。
     *
     * @param id 企业ID
     * @return 产生企业基本信息
     * @throws com.solidwaste.common.BusinessException 当企业不存在时
     */
    ProducerEnterprise getEnterpriseById(Long id);
}
