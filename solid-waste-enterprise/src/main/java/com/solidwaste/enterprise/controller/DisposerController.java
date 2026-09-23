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
 * <p>
 * <b>关键设计约定（安全底线）</b>：
 * <ul>
 *   <li><b>身份只从 JWT 取</b>：{@link CurrentUserUtil#getUserId()} 提供用户ID，
 *       接口层<b>绝不</b>接受客户端传入 userId（否则可越权读写他人企业资料）。</li>
 *   <li><b>用户ID ≠ 企业ID</b>：{@code /info} 系列操作的是用户ID；
 *       {@link #getById} 的路径参数才是企业ID。</li>
 *   <li><b>缓存一致性</b>：{@code getInfo} 会读 Redis 缓存，{@code updateInfo} 会清除
 *       {@code enterprise::disposer:userId:{userId}}；管理端的审核结果不经过本控制器，因此不会触发清缓存。</li>
 * </ul>
 * <p>
 * 注意：本控制器整体要求 {@code ROLE_DISPOSER}，产生企业账号访问会直接 403；
 * {@code /{id}} 虽然语义是公开信息，但仍在鉴权范围内，不是匿名接口（匿名入口见 PublicEnterpriseController）。
 */
@RestController
@RequestMapping("/api/disposer/enterprise")
@PreAuthorize("hasRole('DISPOSER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class DisposerController {

    /** 处置企业业务服务（查询走 Redis 缓存，更新时清缓存） */
    private final DisposerEnterpriseService disposerService;

    /**
     * 获取当前处置企业信息
     * <p>
     * 身份取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 userId</b>。
     * 结果自动缓存到 Redis，缓存 key 为 "enterprise::disposer:userId:{userId}"。
     * <p>
     * 注意：命中缓存时不会访问数据库，返回的可能是审核状态变更前的快照；
     * 未登录时 {@code getUserId()} 抛 401，资料未完善时 Service 抛业务异常。
     *
     * @return 处置企业完整信息
     *         —— 含处置能力、可处置类型等
     * @throws com.solidwaste.common.BusinessException 未登录（401）或企业信息未完善
     */
    @GetMapping("/info")
    public Result<DisposerEnterprise> getInfo() {
        // 用户ID 来自 SecurityContext，缓存键即以此维度生成
        return Result.ok(disposerService.getCurrentEnterprise(CurrentUserUtil.getUserId()));
    }

    /**
     * 更新处置企业信息
     * <p>
     * 支持新增和修改两种模式：如果用户尚未关联企业则创建新记录，
     * 否则更新现有记录。修改后审核状态重置为待审核(0)。
     * 更新成功后清除 Redis 缓存，下次查询时重新加载。身份取自 JWT。
     * <p>
     * 注意：本接口是"修改即回到待审核"的入口，会把管理员此前的审核结论一并清掉；
     * 且 DTO 中未提交的可选字段会以 null 覆盖旧值，前端需整表单提交。
     *
     * @param dto 企业信息 DTO（包含企业名称、联系信息、处置能力等）
     *            —— 其中企业名称/联系人/联系电话/年处置能力由 {@code @Valid} 校验必填
     * @return 操作结果
     *         —— 成功时 message 为"企业信息更新成功"
     * @throws com.solidwaste.common.BusinessException 未登录（401）或必填字段校验失败（400）
     */
    @PutMapping("/info")
    public Result<Void> updateInfo(@Valid @RequestBody DisposerEnterpriseDTO dto) {
        // 服务端从 JWT 推导用户ID，并据此清除该账号对应的缓存键
        disposerService.updateEnterprise(CurrentUserUtil.getUserId(), dto);
        return Result.ok("企业信息更新成功", null);
    }

    /**
     * 按ID查看处置企业公开信息
     * <p>
     * 查询结果自动缓存到 Redis 中，适用于平台其他用户查看企业详情。
     * <p>
     * 注意：路径参数 {@code id} 是<b>企业ID</b>（不是用户ID）；本接口不校验归属，
     * 属于公开信息语义，返回体包含联系方式，不宜在此追加敏感字段（会被一并缓存）。
     *
     * @param id 企业ID
     *           —— t_disposer_enterprise 主键，不可为 null
     * @return 处置企业基本信息
     *         —— 企业不存在时由 Service 抛出业务异常
     * @throws com.solidwaste.common.BusinessException 企业不存在时
     */
    @GetMapping("/{id}")
    public Result<DisposerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(disposerService.getEnterpriseById(id));
    }
}
