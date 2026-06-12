package com.gkzy.solidwaste.enterprise.service;

import com.gkzy.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;

/**
 * 处置企业服务接口 —— 简历中重点负责的处置企业端核心服务
 */
public interface DisposerEnterpriseService {

    /** 获取当前企业信息（优先从Redis缓存读取） */
    DisposerEnterprise getCurrentEnterprise(Long userId);

    /** 更新企业信息 */
    void updateEnterprise(Long userId, DisposerEnterpriseDTO dto);

    /** 根据ID查询企业公开信息（Redis缓存） */
    DisposerEnterprise getEnterpriseById(Long id);
}
