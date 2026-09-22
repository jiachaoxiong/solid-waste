package com.solidwaste.enterprise.controller;

import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * 产生企业控制器 —— 产生企业端核心接口
 * <p>
 * 为固废产生企业（如工厂、建筑工地等）提供企业信息管理功能：
 * <ul>
 *   <li>获取当前登录用户的企业信息</li>
 *   <li>更新企业信息（修改后审核状态重置为待审）</li>
 *   <li>按 ID 查看企业公开信息</li>
 * </ul>
 * <p>
 * 接口路径前缀：/api/producer/enterprise，需要产生企业角色权限。
 * 使用 @Valid 注解对 DTO 进行 Bean Validation 校验，确保必填字段不为空。
 */
@RestController
@RequestMapping("/api/producer/enterprise")
@PreAuthorize("hasRole('PRODUCER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class ProducerController {

    private final ProducerEnterpriseService producerService;

    /**
     * 获取当前产生企业信息
     * <p>
     * 身份取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 userId</b>，
     * 否则任何已登录用户改个参数即可读取他人企业信息（越权访问）。
     *
     * @return 产生企业完整信息
     */
    @GetMapping("/info")
    public Result<ProducerEnterprise> getInfo() {
        return Result.ok(producerService.getCurrentEnterprise(CurrentUserUtil.getUserId()));
    }

    /**
     * 更新产生企业信息
     * <p>
     * 支持新增和修改两种模式：如果用户尚未关联企业则创建新记录，
     * 否则更新现有记录。修改后审核状态重置为待审核(0)。
     * 身份取自 JWT，不再接受客户端传入 userId。
     *
     * @param dto 企业信息 DTO（包含企业名称、行业类型、联系信息等）
     * @return 操作结果
     */
    @PutMapping("/info")
    public Result<Void> updateInfo(@Valid @RequestBody ProducerEnterpriseDTO dto) {
        producerService.updateEnterprise(CurrentUserUtil.getUserId(), dto);
        return Result.ok("企业信息更新成功", null);
    }

    /**
     * 按ID查看产生企业公开信息
     * <p>
     * 适用于平台其他用户查看产生企业的基本信息和行业类型。
     *
     * @param id 企业ID
     * @return 产生企业基本信息
     */
    @GetMapping("/{id}")
    public Result<ProducerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(producerService.getEnterpriseById(id));
    }
}
