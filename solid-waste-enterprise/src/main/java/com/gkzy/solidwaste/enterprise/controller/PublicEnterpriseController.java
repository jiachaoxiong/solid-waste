package com.gkzy.solidwaste.enterprise.controller;

import com.gkzy.solidwaste.common.BusinessException;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 公开企业信息控制器 — 为前台企业详情页提供统一接口
 */
@RestController
@RequestMapping("/api/public/enterprise")
@RequiredArgsConstructor
public class PublicEnterpriseController {

    private final ProducerEnterpriseMapper producerEnterpriseMapper;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /** 获取企业公开详情 */
    @GetMapping("/{type}/{id}")
    public Result<Map<String, Object>> getEnterprise(
            @PathVariable String type,
            @PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();

        if ("producer".equals(type)) {
            ProducerEnterprise e = producerEnterpriseMapper.selectById(id);
            if (e == null) {
                throw new BusinessException("企业不存在");
            }
            result.put("id", e.getId());
            result.put("name", e.getEnterpriseName());
            result.put("type", "PRODUCER");
            result.put("creditCode", e.getCreditCode());
            result.put("industryType", e.getIndustryType());
            result.put("province", e.getProvince());
            result.put("city", e.getCity());
            result.put("address", e.getAddress());
            result.put("contactPerson", e.getContactPerson());
            result.put("contactPhone", e.getContactPhone());
            result.put("description", "-");
        } else if ("disposer".equals(type)) {
            DisposerEnterprise e = disposerEnterpriseMapper.selectById(id);
            if (e == null) {
                throw new BusinessException("企业不存在");
            }
            result.put("id", e.getId());
            result.put("name", e.getEnterpriseName());
            result.put("type", "DISPOSER");
            result.put("creditCode", e.getCreditCode());
            result.put("industryType", "固废处置");
            result.put("province", e.getProvince());
            result.put("city", e.getCity());
            result.put("address", e.getAddress());
            result.put("contactPerson", e.getContactPerson());
            result.put("contactPhone", e.getContactPhone());
            result.put("disposalMethod", e.getDisposalTypes());
            result.put("wasteTypes", e.getDisposalTypes());
            result.put("annualCapacity", e.getDisposalCapacity());
            result.put("qualification", "-");
            result.put("description", "-");
        } else {
            throw new BusinessException("不支持的企业类型");
        }
        return Result.ok(result);
    }
}
