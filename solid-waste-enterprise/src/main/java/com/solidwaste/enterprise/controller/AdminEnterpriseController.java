package com.solidwaste.enterprise.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.enums.AuditStatusEnum;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.EnterpriseAdminMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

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
 * 由于产生企业和处置企业使用不同表存储，列表查询通过 {@link EnterpriseAdminMapper} 的
 * UNION ALL 在<b>数据库侧</b>完成合并、排序与分页（P1-4，取代了原先的「全量查询 + 内存排序 +
 * subList」实现）；审核操作仍通过尝试匹配两种企业类型来执行。
 * <p>
 * 接口路径前缀：/api/admin/enterprise，需要管理员权限。
 */
@RestController
@RequestMapping("/api/admin/enterprise")
@PreAuthorize("hasRole('ADMIN')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class AdminEnterpriseController {

    /** 产生企业 MyBatis-Plus Mapper（审核操作使用） */
    private final ProducerEnterpriseMapper producerMapper;
    /** 处置企业 MyBatis-Plus Mapper（审核操作使用） */
    private final DisposerEnterpriseMapper disposerMapper;
    /** 管理端合并分页查询 Mapper（列表查询使用） */
    private final EnterpriseAdminMapper enterpriseAdminMapper;

    /**
     * 查询企业列表（合并产生企业和处置企业）
     * <p>
     * 通过 {@link EnterpriseAdminMapper} 的 UNION ALL 在数据库侧完成两表合并、
     * 按注册时间倒序排序与分页，应用侧不再加载全量数据（P1-4）。
     *
     * @param auditStatus 审核状态筛选条件（0:待审 1:已通过 2:已驳回），null 表示全部
     * @param page        页码（从1开始）
     * @param size        每页条数（上限见 {@link PageUtils#MAX_SIZE}）
     * @return 分页后的企业列表，每条记录包含企业基本信息和审核状态
     */
    @GetMapping("/list")
    public Result<PageResult<Map<String, Object>>> list(
            @RequestParam(required = false) Integer auditStatus,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {

        int safePage = PageUtils.normalizePage(page);
        int safeSize = PageUtils.normalizeSize(size);

        // 分页由 MyBatis-Plus 分页插件自动改写 SQL 并生成 count 查询
        Page<Map<String, Object>> pageParam = new Page<>(safePage, safeSize);
        IPage<Map<String, Object>> result =
                enterpriseAdminMapper.selectMergedEnterprisePage(pageParam, auditStatus);

        return Result.ok(PageResult.of(result.getTotal(), safePage, safeSize, result.getRecords()));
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
