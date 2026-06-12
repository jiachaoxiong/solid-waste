package com.gkzy.solidwaste.enterprise.service;

import com.gkzy.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;

/**
 * 产生企业服务接口
 */
public interface ProducerEnterpriseService {

    /** 获取当前企业信息 */
    ProducerEnterprise getCurrentEnterprise(Long userId);

    /** 更新企业信息 */
    void updateEnterprise(Long userId, ProducerEnterpriseDTO dto);

    /** 根据ID查询企业公开信息 */
    ProducerEnterprise getEnterpriseById(Long id);
}
