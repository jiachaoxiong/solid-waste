package com.gkzy.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.common.enums.AuditStatusEnum;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.gkzy.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 管理端 - 企业审核控制器
 * 提供企业列表查询（合并产生/处置企业）、审核通过/驳回功能
 */
@RestController
@RequestMapping("/api/admin/enterprise")
@RequiredArgsConstructor
public class AdminEnterpriseController {

    private final ProducerEnterpriseMapper producerMapper;
    private final DisposerEnterpriseMapper disposerMapper;

    /**
     * 企业列表（合并产生企业和处置企业，支持审核状态筛选）
     */
    @GetMapping("/list")
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) Integer auditStatus,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {

        List<Map<String, Object>> all = new ArrayList<>();

        // 查询产生企业
        LambdaQueryWrapper<ProducerEnterprise> pWrapper = new LambdaQueryWrapper<>();
        if (auditStatus != null) {
            pWrapper.eq(ProducerEnterprise::getAuditStatus, auditStatus);
        }
        pWrapper.orderByDesc(ProducerEnterprise::getCreateTime);
        List<ProducerEnterprise> producers = producerMapper.selectList(pWrapper);
        for (ProducerEnterprise p : producers) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getEnterpriseName());
            item.put("type", "PRODUCER");
            item.put("creditCode", p.getCreditCode());
            item.put("city", p.getCity());
            item.put("industryType", p.getIndustryType());
            item.put("contactPerson", p.getContactPerson());
            item.put("contactPhone", p.getContactPhone());
            item.put("address", p.getAddress());
            item.put("auditStatus", p.getAuditStatus());
            item.put("registerTime", p.getCreateTime());
            all.add(item);
        }

        // 查询处置企业
        LambdaQueryWrapper<DisposerEnterprise> dWrapper = new LambdaQueryWrapper<>();
        if (auditStatus != null) {
            dWrapper.eq(DisposerEnterprise::getAuditStatus, auditStatus);
        }
        dWrapper.orderByDesc(DisposerEnterprise::getCreateTime);
        List<DisposerEnterprise> disposers = disposerMapper.selectList(dWrapper);
        for (DisposerEnterprise d : disposers) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", d.getId());
            item.put("name", d.getEnterpriseName());
            item.put("type", "DISPOSER");
            item.put("creditCode", d.getCreditCode());
            item.put("city", d.getCity());
            item.put("disposalMethod", d.getDisposalTypes());
            item.put("annualCapacity", d.getDisposalCapacity());
            item.put("contactPerson", d.getContactPerson());
            item.put("contactPhone", d.getContactPhone());
            item.put("address", d.getAddress());
            item.put("auditStatus", d.getAuditStatus());
            item.put("registerTime", d.getCreateTime());
            all.add(item);
        }

        // 按注册时间倒序排序，null值排最后
        all.sort((a, b) -> {
            LocalDateTime ta = (LocalDateTime) a.get("registerTime");
            LocalDateTime tb = (LocalDateTime) b.get("registerTime");
            if (ta == null && tb == null) return 0;
            if (ta == null) return 1;
            if (tb == null) return -1;
            return tb.compareTo(ta);
        });

        // 手动分页
        int start = (page - 1) * size;
        int end = Math.min(start + size, all.size());
        List<Map<String, Object>> records = start < all.size() ? all.subList(start, end) : List.of();

        return Result.ok(PageResult.of((long) all.size(), page, size, records));
    }

    /**
     * 审核通过 — 根据ID尝试匹配产生企业或处置企业
     */
    @PutMapping("/{id}/approve")
    public Result<Void> approve(@PathVariable Long id) {
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            producer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已通过审核", null);
        }
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            disposer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已通过审核", null);
        }
        return Result.ok("企业不存在", null);
    }

    /**
     * 审核驳回 — 根据ID尝试匹配产生企业或处置企业
     */
    @PutMapping("/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, @RequestParam(required = false) String reason) {
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            producer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已驳回", null);
        }
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            disposer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已驳回", null);
        }
        return Result.ok("企业不存在", null);
    }
}
