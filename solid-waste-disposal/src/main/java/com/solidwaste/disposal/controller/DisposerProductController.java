package com.solidwaste.disposal.controller;

import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;
import com.solidwaste.disposal.service.DisposalProductService;
import com.solidwaste.enterprise.service.DisposerEnterpriseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 再生产品控制器
 * <p>
 * 处置企业发布和管理通过固废资源化利用生产的再生产品。
 * 展示处置企业的资源化利用成果，促进再生产品的市场化推广。
 * <p>
 * 身份一律取自 JWT（{@link CurrentUserUtil}），<b>不再接受客户端传入 disposerId</b>；
 * t_disposal_product.disposer_id 存的是企业ID，由服务端完成 userId → 企业ID 的解析。
 * 修改/删除产品时，服务层会校验该产品确实属于当前登录企业。
 * <p>
 * <b>补充约定</b>：
 * <ul>
 *   <li>{@code GET /list} 只返回<b>上架</b>产品，下架产品对前端不可见；</li>
 *   <li>{@code DELETE} 是软删除（状态置为下架），记录保留；目前没有提供重新上架的接口；</li>
 *   <li>新增接口没有请求体归属字段，产品归属固定为当前登录企业，避免把产品挂到别人名下。</li>
 * </ul>
 * <p>
 * <b>注意</b>：所有接口在解析企业ID时若发现用户尚未完善企业信息，会抛「企业信息未完善」业务异常，
 * 前端应据此引导用户先补全企业资料，而不是当作系统错误处理。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/disposer/product")
@PreAuthorize("hasRole('DISPOSER')")  // 纵深防御：与 URL 级规则双重保障，避免路径重构后权限被静默降级
@RequiredArgsConstructor
public class DisposerProductController {

    private final DisposalProductService productService;
    private final DisposerEnterpriseService disposerEnterpriseService;

    /**
     * 解析当前登录用户绑定的处置企业ID
     *
     * @return 当前登录用户对应的处置企业ID
     * @throws com.solidwaste.common.BusinessException 如果当前用户尚未完善处置企业信息
     */
    private Long currentDisposerEnterpriseId() {
        return disposerEnterpriseService.getCurrentEnterprise(CurrentUserUtil.getUserId()).getId();
    }

    /**
     * 获取处置企业的再生产品列表
     * <p>
     * 仅返回上架状态的产品，按创建时间倒序排列。产品范围限定为当前登录企业。
     *
     * @return 产品列表
     * @throws com.solidwaste.common.BusinessException 如果当前用户尚未完善处置企业信息
     */
    @GetMapping("/list")
    public Result<List<DisposalProduct>> list() {
        // 企业ID由服务端从 JWT 解析，客户端无法查看其他企业的产品
        return Result.ok(productService.listByDisposer(currentDisposerEnterpriseId()));
    }

    /**
     * 处置企业新增再生产品
     * <p>
     * 新增后产品状态自动设为「上架」，归属为当前登录企业。
     *
     * @param dto 产品信息，包含名称、描述、原料来源
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 如果当前用户尚未完善处置企业信息
     */
    @PostMapping
    public Result<Void> add(@Valid @RequestBody DisposalProductDTO dto) {
        // 归属企业用服务端解析出的企业ID，请求体里即使带 disposerId 也不会生效
        productService.add(currentDisposerEnterpriseId(), dto);
        return Result.ok("产品添加成功", null);
    }

    /**
     * 修改再生产品信息
     *
     * @param productId 产品ID（路径参数）
     * @param dto       修改后的产品信息
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 如果产品不存在，或不属于当前登录用户的企业（403）
     */
    @PutMapping("/{productId}")
    public Result<Void> update(@PathVariable Long productId, @Valid @RequestBody DisposalProductDTO dto) {
        // 这里传的是用户ID，服务层会换算成企业ID后校验产品归属
        productService.update(productId, CurrentUserUtil.getUserId(), dto);
        return Result.ok("产品修改成功", null);
    }

    /**
     * 删除再生产品（软删除，设状态为下架）
     *
     * @param productId 产品ID（路径参数）
     * @return 操作结果
     * @throws com.solidwaste.common.BusinessException 如果产品不存在，或不属于当前登录用户的企业（403）
     */
    @DeleteMapping("/{productId}")
    public Result<Void> delete(@PathVariable Long productId) {
        // 软删除：仅把状态置为下架，历史数据仍可用于溯源
        productService.delete(productId, CurrentUserUtil.getUserId());
        return Result.ok("产品已删除", null);
    }
}
