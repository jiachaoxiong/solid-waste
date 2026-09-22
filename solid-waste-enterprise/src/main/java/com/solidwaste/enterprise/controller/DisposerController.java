package com.solidwaste.enterprise.controller;

import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.service.DisposerEnterpriseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 处置企业控制器 —— 处置企业端核心接口
 * <p>
 * 为固废处置企业提供企业信息管理功能：
 * <ul>
 *   <li>获取当前登录用户的企业信息（带 Redis 缓存）</li>
 *   <li>更新企业信息（修改后审核状态重置为待审）</li>
 *   <li>按 ID 查看企业公开信息</li>
 * </ul>
 * <p>
 * 接口路径前缀：/api/disposer/enterprise，需要处置企业角色权限。
 * 使用 @Valid 注解对 DTO 进行 Bean Validation 校验。
 * <p>
 * 简历重点：本模块实现了 Redis 缓存加速企业信息查询，降低数据库压力。
 */
@RestController
@RequestMapping("/api/disposer/enterprise")
@PreAuthorize("hasRole('DISPOSER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class DisposerController {

    private final DisposerEnterpriseService disposerService;

    /**
     * 获取当前处置企业信息
     * <p>
     * 身份取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 userId</b>。
     * 结果自动缓存到 Redis，缓存 key 为 "enterprise::disposer:userId:{userId}"。
     *
     * @return 处置企业完整信息
     */
    @GetMapping("/info")
    public Result<DisposerEnterprise> getInfo() {
        return Result.ok(disposerService.getCurrentEnterprise(CurrentUserUtil.getUserId()));
    }

    /**
     * 更新处置企业信息
     * <p>
     * 支持新增和修改两种模式：如果用户尚未关联企业则创建新记录，
     * 否则更新现有记录。修改后审核状态重置为待审核(0)。
     * 更新成功后清除 Redis 缓存，下次查询时重新加载。身份取自 JWT。
     *
     * @param dto 企业信息 DTO（包含企业名称、联系信息、处置能力等）
     * @return 操作结果
     */
    @PutMapping("/info")
    public Result<Void> updateInfo(@Valid @RequestBody DisposerEnterpriseDTO dto) {
        disposerService.updateEnterprise(CurrentUserUtil.getUserId(), dto);
        return Result.ok("企业信息更新成功", null);
    }

    /**
     * 按ID查看处置企业公开信息
     * <p>
     * 查询结果自动缓存到 Redis 中，适用于平台其他用户查看企业详情。
     *
     * @param id 企业ID
     * @return 处置企业基本信息
     */
    @GetMapping("/{id}")
    public Result<DisposerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(disposerService.getEnterpriseById(id));
    }
}
