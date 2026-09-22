package com.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 管理端 - 企业审核控制器
 * <p>
 * 为系统管理员提供企业信息的综合管理功能：
 * <ul>
 *   <li><b>企业列表查询</b>：合并展示产生企业和处置企业，支持按审核状态筛选和分页</li>
 *   <li><b>审核通过</b>：将企业审核状态改为"已通过"</li>
 *   <li><b>审核驳回</b>：将企业审核状态改为"已驳回"</li>
 * </ul>
 * <p>
 * 由于产生企业和处置企业使用不同表存储，本控制器采用先查产生企业再查处置企业的策略，
 * 最后将结果合并、排序、分页后统一返回。审核操作也通过尝试匹配两种企业类型来执行。
 * <p>
 * 接口路径前缀：/api/admin/enterprise，需要管理员权限。
 */
@RestController
@RequestMapping("/api/admin/enterprise")
@PreAuthorize("hasRole('ADMIN')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class AdminEnterpriseController {

    /** 产生企业 MyBatis-Plus Mapper */
    private final ProducerEnterpriseMapper producerMapper;
    /** 处置企业 MyBatis-Plus Mapper */
    private final DisposerEnterpriseMapper disposerMapper;

    /**
     * 查询企业列表（合并产生企业和处置企业）
     * <p>
     * 分别查询产生企业表和处置企业表，将结果合并为统一的 Map 列表，
     * 按注册时间倒序排序后进行手动分页。
     *
     * @param auditStatus 审核状态筛选条件（0:待审 1:已通过 2:已驳回），null 表示全部
     * @param page        页码（从1开始）
     * @param size        每页条数
     * @return 分页后的企业列表，每条记录包含企业基本信息和审核状态
     */
    @GetMapping("/list")
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) Integer auditStatus,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {

        List<Map<String, Object>> all = new ArrayList<>();

        // 查询产生企业——按审核状态筛选，按创建时间倒序
        LambdaQueryWrapper<ProducerEnterprise> pWrapper = new LambdaQueryWrapper<>();
        if (auditStatus != null) {
            pWrapper.eq(ProducerEnterprise::getAuditStatus, auditStatus);
        }
        pWrapper.orderByDesc(ProducerEnterprise::getCreateTime);
        List<ProducerEnterprise> producers = producerMapper.selectList(pWrapper);
        for (ProducerEnterprise p : producers) {
            // 将实体字段映射到统一的 Map 结构，便于前端统一处理两种企业类型
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getEnterpriseName());
            item.put("type", "PRODUCER");  // 企业类型标识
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

        // 查询处置企业——按审核状态筛选，按创建时间倒序
        LambdaQueryWrapper<DisposerEnterprise> dWrapper = new LambdaQueryWrapper<>();
        if (auditStatus != null) {
            dWrapper.eq(DisposerEnterprise::getAuditStatus, auditStatus);
        }
        dWrapper.orderByDesc(DisposerEnterprise::getCreateTime);
        List<DisposerEnterprise> disposers = disposerMapper.selectList(dWrapper);
        for (DisposerEnterprise d : disposers) {
            // 处置企业的特有字段：处置方式、年处置能力
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", d.getId());
            item.put("name", d.getEnterpriseName());
            item.put("type", "DISPOSER");  // 企业类型标识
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

        // 合并后按注册时间倒序排序（最新的在前），null值排最后
        all.sort((a, b) -> {
            LocalDateTime ta = (LocalDateTime) a.get("registerTime");
            LocalDateTime tb = (LocalDateTime) b.get("registerTime");
            if (ta == null && tb == null) return 0;
            if (ta == null) return 1;   // a 的注册时间为 null，排后面
            if (tb == null) return -1;  // b 的注册时间为 null，排后面
            return tb.compareTo(ta);    // 倒序
        });

        // 手动分页——先归一化分页参数（防止 size 过大导致大范围 subList），再计算起止索引
        int safePage = PageUtils.normalizePage(page);
        int safeSize = PageUtils.normalizeSize(size);
        int start = (safePage - 1) * safeSize;
        int end = Math.min(start + safeSize, all.size());
        List<Map<String, Object>> records = start < all.size() ? all.subList(start, end) : List.of();

        return Result.ok(PageResult.of((long) all.size(), safePage, safeSize, records));
    }

    /**
     * 审核通过企业
     * <p>
     * 根据ID依次尝试匹配产生企业和处置企业，找到后将其审核状态设为"已通过"。
     * 如果两种类型都没有匹配到，返回"企业不存在"。
     *
     * @param id 企业ID（可能属于产生企业表或处置企业表）
     * @return 操作结果
     */
    @PutMapping("/{id}/approve")
    public Result<Void> approve(@PathVariable Long id) {
        // 先尝试匹配产生企业
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            producer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已通过审核", null);
        }
        // 再尝试匹配处置企业
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            disposer.setAuditStatus(AuditStatusEnum.APPROVED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已通过审核", null);
        }
        return Result.ok("企业不存在", null);
    }

    /**
     * 审核驳回企业
     * <p>
     * 根据ID依次尝试匹配产生企业和处置企业，找到后将其审核状态设为"已驳回"。
     * 如果两种类型都没有匹配到，返回"企业不存在"。
     *
     * @param id     企业ID（可能属于产生企业表或处置企业表）
     * @param reason 驳回原因（可选，暂未持久化存储）
     * @return 操作结果
     */
    @PutMapping("/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, @RequestParam(required = false) String reason) {
        // 先尝试匹配产生企业
        ProducerEnterprise producer = producerMapper.selectById(id);
        if (producer != null) {
            producer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            producerMapper.updateById(producer);
            return Result.ok("已驳回", null);
        }
        // 再尝试匹配处置企业
        DisposerEnterprise disposer = disposerMapper.selectById(id);
        if (disposer != null) {
            disposer.setAuditStatus(AuditStatusEnum.REJECTED.getCode());
            disposerMapper.updateById(disposer);
            return Result.ok("已驳回", null);
        }
        return Result.ok("企业不存在", null);
    }
}
