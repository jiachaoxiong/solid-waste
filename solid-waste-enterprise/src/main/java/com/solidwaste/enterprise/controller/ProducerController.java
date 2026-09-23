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
 * <p>
 * <b>关键设计约定（安全底线）</b>：
 * <ul>
 *   <li><b>身份只从 JWT 取</b>：所有"我的资料"接口都用 {@link CurrentUserUtil#getUserId()} 推导
 *       用户ID，<b>不接受客户端传入 userId</b> —— 否则任何已登录用户改个参数就能读写他人企业资料（越权/IDOR）。</li>
 *   <li><b>用户ID ≠ 企业ID</b>：这里的接口入参/身份都是<b>用户ID</b>；
 *       唯一形参是企业ID 的是 {@link #getById}，它是"看别人的公开资料"。</li>
 *   <li><b>越权校验位置</b>：归属校验由"按当前用户ID查企业"这一查询天然完成
 *       （查不到就是没有资料），因此本控制器没有再写显式的 403 判断。</li>
 * </ul>
 * <p>
 * 注意：{@code /{id}} 与 {@code /info} 同在一个受 {@code @PreAuthorize("hasRole('PRODUCER'))"} 保护的
 * 控制器下，所以"公开信息"实际仍要求携带产生企业身份的 Token，并非匿名可访问。
 */
@RestController
@RequestMapping("/api/producer/enterprise")
@PreAuthorize("hasRole('PRODUCER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class ProducerController {

    /** 产生企业业务服务（查询/更新企业资料） */
    private final ProducerEnterpriseService producerService;

    /**
     * 获取当前产生企业信息
     * <p>
     * 身份取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 userId</b>，
     * 否则任何已登录用户改个参数即可读取他人企业信息（越权访问）。
     * <p>
     * 注意：{@code getUserId()} 在未登录/登录过期时抛 401；若该账号尚未完善企业资料，
     * Service 会抛出"企业信息未完善"的业务异常，前端应据此跳转到资料填写页。
     *
     * @return 产生企业完整信息
     *         —— 未登录时由全局异常处理器返回 401，资料未完善时返回业务错误提示
     * @throws com.solidwaste.common.BusinessException code=401（未登录）或资料未完善
     */
    @GetMapping("/info")
    public Result<ProducerEnterprise> getInfo() {
        // 身份从 SecurityContext 读取，用户ID → 企业资料由 Service 完成换算
        return Result.ok(producerService.getCurrentEnterprise(CurrentUserUtil.getUserId()));
    }

    /**
     * 更新产生企业信息
     * <p>
     * 支持新增和修改两种模式：如果用户尚未关联企业则创建新记录，
     * 否则更新现有记录。修改后审核状态重置为待审核(0)。
     * 身份取自 JWT，不再接受客户端传入 userId。
     * <p>
     * 注意：本接口每次调用都会把审核状态打回 0 —— 即资料"改完就能用"并不成立，
     * 需要管理员重新审核通过后才会在管理端视为通过状态。
     * <p>
     * 注意：{@code @Valid} 只校验企业名称/联系人/联系电话，其余字段可为空且会以 null 覆盖旧值。
     *
     * @param dto 企业信息 DTO（包含企业名称、行业类型、联系信息等）
     *            —— 必填项由 {@code @Valid} 校验
     * @return 操作结果
     *         —— 成功时 message 为"企业信息更新成功"
     * @throws com.solidwaste.common.BusinessException 未登录（401）或必填字段校验失败（400）
     */
    @PutMapping("/info")
    public Result<Void> updateInfo(@Valid @RequestBody ProducerEnterpriseDTO dto) {
        // 归属由服务端从 JWT 推导，DTO 中不含 id/userId，天然无法越权修改他人资料
        producerService.updateEnterprise(CurrentUserUtil.getUserId(), dto);
        return Result.ok("企业信息更新成功", null);
    }

    /**
     * 按ID查看产生企业公开信息
     * <p>
     * 适用于平台其他用户查看产生企业的基本信息和行业类型。
     * <p>
     * 注意：这里的 {@code id} 是<b>企业ID</b>（不是用户ID）；本接口不做归属校验，
     * 任意持有效 Token 的用户都可查询任意企业，返回体中包含联系人电话等字段，请勿在其中追加敏感信息。
     *
     * @param id 企业ID
     *           —— 路径变量，不可为 null
     * @return 产生企业基本信息
     *         —— 企业不存在时由 Service 抛出业务异常
     * @throws com.solidwaste.common.BusinessException 企业不存在时
     */
    @GetMapping("/{id}")
    public Result<ProducerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(producerService.getEnterpriseById(id));
    }
}
