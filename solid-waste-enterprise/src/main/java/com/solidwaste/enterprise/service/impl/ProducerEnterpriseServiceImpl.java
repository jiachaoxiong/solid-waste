package com.solidwaste.enterprise.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 产生企业服务实现
 * <p>
 * 提供产生企业信息的增删改查功能，核心特性：
 * <ul>
 *   <li><b>事务管理</b>：更新操作使用 @Transactional 确保数据一致性</li>
 *   <li><b>审核重置</b>：每次更新企业信息后自动将审核状态重置为待审核(0)，
 *       确保修改后的企业信息经过管理员重新审核</li>
 *   <li><b>新增/更新合一</b>：updateEnterprise 方法同时支持首次创建和后续更新</li>
 * </ul>
 * <p>
 * 与处置企业服务不同，当前版本产生企业未使用 Redis 缓存，
 * 每次查询直接从 MySQL 读取。
 */
@Service
@RequiredArgsConstructor
public class ProducerEnterpriseServiceImpl implements ProducerEnterpriseService {

    private final ProducerEnterpriseMapper producerMapper;

    /**
     * 根据用户ID获取当前产生企业信息
     * <p>
     * 通过 LambdaQueryWrapper 构建查询条件，根据 userId 查询关联的产生企业记录。
     * 如果用户尚未完善企业信息，抛出异常通知前端引导用户完善。
     *
     * @param userId 用户ID
     * @return 产生企业信息（包含基本信息、行业类型等）
     * @throws BusinessException 当企业信息尚未完善时抛出
     */
    @Override
    public ProducerEnterprise getCurrentEnterprise(Long userId) {
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            throw new BusinessException("企业信息未完善，请先完善企业信息");
        }
        return enterprise;
    }

    /**
     * 更新产生企业信息（事务操作）
     * <p>
     * 支持两种模式：
     * <ol>
     *   <li><b>新增</b>：用户首次完善企业信息，创建新记录，审核状态设为待审(0)</li>
     *   <li><b>修改</b>：更新已有企业信息，审核状态重置为待审(0)，
     *       使用 BeanUtil.copyProperties 跳过 id/userId/createTime 字段避免覆盖关键数据</li>
     * </ol>
     * <p>
     * 使用 @Transactional 确保操作原子性。
     *
     * @param userId 用户ID
     * @param dto    企业信息 DTO
     */
    @Override
    @Transactional
    public void updateEnterprise(Long userId, ProducerEnterpriseDTO dto) {
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            // 首次完善企业信息——创建新记录
            enterprise = new ProducerEnterprise();
            enterprise.setUserId(userId);
            BeanUtil.copyProperties(dto, enterprise);
            enterprise.setAuditStatus(0); // 新企业设为待审核
            producerMapper.insert(enterprise);
        } else {
            // 更新已有企业信息——跳过 id/userId/createTime 避免覆盖关键字段
            BeanUtil.copyProperties(dto, enterprise, "id", "userId", "createTime");
            enterprise.setAuditStatus(0); // 修改后需重新审核
            producerMapper.updateById(enterprise);
        }
    }

    /**
     * 根据ID查询企业公开信息
     * <p>
     * 适用于其他用户查看产生企业的基本信息和行业类型。
     *
     * @param id 企业ID
     * @return 产生企业信息
     * @throws BusinessException 当企业不存在时抛出
     */
    @Override
    public ProducerEnterprise getEnterpriseById(Long id) {
        ProducerEnterprise enterprise = producerMapper.selectById(id);
        if (enterprise == null) {
            throw new BusinessException("企业不存在");
        }
        return enterprise;
    }
}
