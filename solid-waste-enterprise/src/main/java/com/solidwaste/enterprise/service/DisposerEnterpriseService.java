package com.solidwaste.enterprise.service;

import com.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;

/**
 * 处置企业服务接口 —— 处置企业端核心业务逻辑
 * <p>
 * 定义处置企业信息的查询和更新操作。
 * 简历重点：本接口的实现类使用 Redis 缓存 + Spring Cache 注解，
 * 实现了企业信息的高效查询，将高频查询响应时间降低一个数量级。
 *
 * @see com.solidwaste.enterprise.service.impl.DisposerEnterpriseServiceImpl 具体实现
 */
public interface DisposerEnterpriseService {

    /**
     * 获取当前登录用户关联的处置企业信息
     * <p>
     * 优先从 Redis 缓存读取，缓存未命中时查询 MySQL 并自动缓存。
     *
     * @param userId 用户ID
     * @return 处置企业完整信息
     * @throws com.solidwaste.common.BusinessException 当企业信息未完善时
     */
    DisposerEnterprise getCurrentEnterprise(Long userId);

    /**
     * 更新处置企业信息（新增或修改）
     * <p>
     * 修改后自动清除 Redis 缓存，并将审核状态重置为待审核(0)。
     *
     * @param userId 用户ID
     * @param dto    企业信息 DTO
     */
    void updateEnterprise(Long userId, DisposerEnterpriseDTO dto);

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 查询结果自动缓存到 Redis，适用于平台其他用户查看企业详情。
     *
     * @param id 企业ID
     * @return 处置企业基本信息
     * @throws com.solidwaste.common.BusinessException 当企业不存在时
     */
    DisposerEnterprise getEnterpriseById(Long id);
}
