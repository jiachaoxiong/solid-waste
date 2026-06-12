package com.gkzy.solidwaste.enterprise.controller;

import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.enterprise.dto.DisposerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.DisposerEnterprise;
import com.gkzy.solidwaste.enterprise.service.DisposerEnterpriseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 处置企业控制器
 * ★ 简历中重点负责的模块
 */
@RestController
@RequestMapping("/api/disposer/enterprise")
@RequiredArgsConstructor
public class DisposerController {

    private final DisposerEnterpriseService disposerService;

    /** 获取当前处置企业信息（Redis缓存加速） */
    @GetMapping("/info")
    public Result<DisposerEnterprise> getInfo(@RequestParam Long userId) {
        return Result.ok(disposerService.getCurrentEnterprise(userId));
    }

    /** 更新处置企业信息 */
    @PutMapping("/info")
    public Result<Void> updateInfo(@RequestParam Long userId, @Valid @RequestBody DisposerEnterpriseDTO dto) {
        disposerService.updateEnterprise(userId, dto);
        return Result.ok("企业信息更新成功", null);
    }

    /** 查看处置企业公开信息 */
    @GetMapping("/{id}")
    public Result<DisposerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(disposerService.getEnterpriseById(id));
    }
}
