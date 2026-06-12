package com.gkzy.solidwaste.enterprise.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.service.ProducerEnterpriseService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 产生企业服务实现
 */
@Service
@RequiredArgsConstructor
public class ProducerEnterpriseServiceImpl implements ProducerEnterpriseService {

    private final ProducerEnterpriseMapper producerMapper;

    @Override
    public ProducerEnterprise getCurrentEnterprise(Long userId) {
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            throw new BusinessException("企业信息未完善，请先完善企业信息");
        }
        return enterprise;
    }

    @Override
    @Transactional
    public void updateEnterprise(Long userId, ProducerEnterpriseDTO dto) {
        ProducerEnterprise enterprise = producerMapper.selectOne(
                new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getUserId, userId));
        if (enterprise == null) {
            enterprise = new ProducerEnterprise();
            enterprise.setUserId(userId);
            BeanUtil.copyProperties(dto, enterprise);
            enterprise.setAuditStatus(0); // 待审核
            producerMapper.insert(enterprise);
        } else {
            BeanUtil.copyProperties(dto, enterprise, "id", "userId", "createTime");
            enterprise.setAuditStatus(0); // 修改后重新审核
            producerMapper.updateById(enterprise);
        }
    }

    @Override
    public ProducerEnterprise getEnterpriseById(Long id) {
        ProducerEnterprise enterprise = producerMapper.selectById(id);
        if (enterprise == null) {
            throw new BusinessException("企业不存在");
        }
        return enterprise;
    }
}
