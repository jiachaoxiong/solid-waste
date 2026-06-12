package com.gkzy.solidwaste.disposal.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.disposal.dto.DisposalProductDTO;
import com.gkzy.solidwaste.disposal.entity.DisposalProduct;
import com.gkzy.solidwaste.disposal.service.DisposalProductService;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 再生产品控制器
 */
@RestController
@RequestMapping("/api/disposer/product")
@RequiredArgsConstructor
public class DisposerProductController {

    private final DisposalProductService productService;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;

    /** 获取产品列表（disposerId参数为userId，内部转换为企业ID） */
    @GetMapping("/list")
    public Result<List<DisposalProduct>> list(@RequestParam Long disposerId) {
        // 通过userId查找对应的处置企业
        DisposerEnterprise enterprise = disposerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        Long enterpriseId = enterprise != null ? enterprise.getId() : disposerId;
        return Result.ok(productService.listByDisposer(enterpriseId));
    }

    /** 新增产品（disposerId参数为userId，内部转换为企业ID） */
    @PostMapping
    public Result<Void> add(@RequestParam Long disposerId, @Valid @RequestBody DisposalProductDTO dto) {
        DisposerEnterprise enterprise = disposerEnterpriseMapper.selectOne(
                new LambdaQueryWrapper<DisposerEnterprise>().eq(DisposerEnterprise::getUserId, disposerId));
        Long enterpriseId = enterprise != null ? enterprise.getId() : disposerId;
        productService.add(enterpriseId, dto);
        return Result.ok("产品添加成功", null);
    }

    /** 修改产品 */
    @PutMapping("/{productId}")
    public Result<Void> update(@PathVariable Long productId, @Valid @RequestBody DisposalProductDTO dto) {
        productService.update(productId, dto);
        return Result.ok("产品修改成功", null);
    }

    /** 删除产品 */
    @DeleteMapping("/{productId}")
    public Result<Void> delete(@PathVariable Long productId) {
        productService.delete(productId);
        return Result.ok("产品已删除", null);
    }
}
