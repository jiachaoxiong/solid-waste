package com.solidwaste.disposal.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.Result;
import com.solidwaste.disposal.dto.DisposalProductDTO;
import com.solidwaste.disposal.entity.DisposalProduct;
import com.solidwaste.disposal.service.DisposalProductService;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 再生产品控制器
 * <p>
 * 处置企业发布和管理通过固废资源化利用生产的再生产品。
 * 展示处置企业的资源化利用成果，促进再生产品的市场化推广。
 * <p>
 * 注意：disposerId参数为userId，内部会自动转换为处置企业ID。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api/disposer/product")
@RequiredArgsConstructor
public class DisposerProductController {

    private final DisposalProductService productService;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /**
     * 获取处置企业的再生产品列表
     * <p>
     * 仅返回上架状态的产品，按创建时间倒序排列。
     *
     * @param disposerId 处置企业用户ID（内部自动转换为企业ID）
     * @return 产品列表
     */
    @GetMapping("/list")
    public Result<List<DisposalProduct>> list(@RequestParam Long disposerId) {
        // 通过userId查找对应的处置企业，兼容前端直接传企业ID的场景
        DisposerEnterprise enterprise = disposerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        Long enterpriseId = enterprise != null ? enterprise.getId() : disposerId;
        return Result.ok(productService.listByDisposer(enterpriseId));
    }

    /**
     * 处置企业新增再生产品
     * <p>
     * 新增后产品状态自动设为「上架」。
     *
     * @param disposerId 处置企业用户ID（内部自动转换为企业ID）
     * @param dto        产品信息，包含名称、描述、原料来源
     * @return 操作结果
     */
    @PostMapping
    public Result<Void> add(@RequestParam Long disposerId, @Valid @RequestBody DisposalProductDTO dto) {
        // 通过userId查找对应的处置企业
        DisposerEnterprise enterprise = disposerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        Long enterpriseId = enterprise != null ? enterprise.getId() : disposerId;
        productService.add(enterpriseId, dto);
        return Result.ok("产品添加成功", null);
    }

    /**
     * 修改再生产品信息
     *
     * @param productId 产品ID（路径参数）
     * @param dto       修改后的产品信息
     * @return 操作结果
     */
    @PutMapping("/{productId}")
    public Result<Void> update(@PathVariable Long productId, @Valid @RequestBody DisposalProductDTO dto) {
        productService.update(productId, dto);
        return Result.ok("产品修改成功", null);
    }

    /**
     * 删除再生产品（软删除，设状态为下架）
     *
     * @param productId 产品ID（路径参数）
     * @return 操作结果
     */
    @DeleteMapping("/{productId}")
    public Result<Void> delete(@PathVariable Long productId) {
        productService.delete(productId);
        return Result.ok("产品已删除", null);
    }
}
