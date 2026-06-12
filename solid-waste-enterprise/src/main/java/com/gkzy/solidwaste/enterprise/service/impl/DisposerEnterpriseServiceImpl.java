package com.gkzy.solidwaste.enterprise.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.service.DisposerEnterpriseService;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 处置企业服务实现
 * ★ 使用Redis缓存企业基本信息，提高高频查询速率
 */
@Service
@RequiredArgsConstructor
public class DisposerEnterpriseServiceImpl implements DisposerEnterpriseService {

    private final DisposerEnterpriseMapper disposerMapper;

    @Override
    @Cacheable(value = "enterprise", key = "'disposer:userId:' + #userId")
    public DisposerEnterprise getCurrentEnterprise(Long userId) {
        DisposerEnterprise enterprise = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, userId));
        if (enterprise == null) {
            throw new BusinessException("企业信息未完善，请先完善企业信息");
        }
        return enterprise;
    }

    @Override
    @Transactional
    @CacheEvict(value = "enterprise", key = "'disposer:userId:' + #userId")
    public void updateEnterprise(Long userId, DisposerEnterpriseDTO dto) {
        DisposerEnterprise enterprise = disposerMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, userId));
        if (enterprise == null) {
            enterprise = new DisposerEnterprise();
            enterprise.setUserId(userId);
            BeanUtil.copyProperties(dto, enterprise);
            enterprise.setAuditStatus(0);
            disposerMapper.insert(enterprise);
        } else {
            BeanUtil.copyProperties(dto, enterprise, "id", "userId", "createTime");
            enterprise.setAuditStatus(0);
            disposerMapper.updateById(enterprise);
        }
    }

    @Override
    @Cacheable(value = "enterprise", key = "'disposer:id:' + #id")
    public DisposerEnterprise getEnterpriseById(Long id) {
        DisposerEnterprise enterprise = disposerMapper.selectById(id);
        if (enterprise == null) {
            throw new BusinessException("企业不存在");
        }
        return enterprise;
    }
}
