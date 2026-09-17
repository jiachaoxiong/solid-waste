package com.solidwaste.enterprise.controller;

import com.solidwaste.common.BusinessException;
import com.solidwaste.common.Result;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 公开企业信息控制器 —— 为前台企业详情页提供统一接口
 * <p>
 * 无需登录即可访问的企业公开信息查询接口。
 * 通过 URL 路径中的 type 参数区分产生企业(producer)和处置企业(disposer)，
 * 返回统一的 Map 结构，便于前端企业详情页使用。
 * <p>
 * 接口路径前缀：/api/public/enterprise，公开访问，无需任何权限。
 */
@RestController
@RequestMapping("/api/public/enterprise")
@RequiredArgsConstructor
public class PublicEnterpriseController {

    private final ProducerEnterpriseMapper producerEnterpriseMapper;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /**
     * 获取企业公开详情
     * <p>
     * 根据企业类型和ID查询企业的公开信息。产生企业和处置企业返回的字段略有不同：
     * 处置企业额外包含处置方式(disposalMethod)、年处置能力(annualCapacity)等字段。
     *
     * @param type 企业类型（"producer" 或 "disposer"）
     * @param id   企业ID
     * @return 企业公开信息（Map 结构，字段因类型而异）
     * @throws BusinessException 当企业不存在或类型不支持时抛出
     */
    @GetMapping("/{type}/{id}")
    public Result<Map<String, Object>> getEnterprise(
            @PathVariable String type,
            @PathVariable Long id) {
        Map<String, Object> result = new HashMap<>();

        if ("producer".equals(type)) {
            // 查询产生企业的公开信息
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
            result.put("description", "-");  // 暂未实现企业简介字段
        } else if ("disposer".equals(type)) {
            // 查询处置企业的公开信息（包含处置能力和废物类型等特有字段）
            DisposerEnterprise e = disposerEnterpriseMapper.selectById(id);
            if (e == null) {
                throw new BusinessException("企业不存在");
            }
            result.put("id", e.getId());
            result.put("name", e.getEnterpriseName());
            result.put("type", "DISPOSER");
            result.put("creditCode", e.getCreditCode());
            result.put("industryType", "固废处置");  // 处置企业固定行业类型
            result.put("province", e.getProvince());
            result.put("city", e.getCity());
            result.put("address", e.getAddress());
            result.put("contactPerson", e.getContactPerson());
            result.put("contactPhone", e.getContactPhone());
            result.put("disposalMethod", e.getDisposalTypes());
            result.put("wasteTypes", e.getDisposalTypes());
            result.put("annualCapacity", e.getDisposalCapacity());  // 年处置能力(吨)
            result.put("qualification", "-");  // 暂未实现资质信息
            result.put("description", "-");    // 暂未实现企业简介字段
        } else {
            throw new BusinessException("不支持的企业类型");
        }
        return Result.ok(result);
    }
}
