package com.gkzy.solidwaste.enterprise.controller;

import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.enterprise.dto.ProducerEnterpriseDTO;
import com.gkzy.solidwaste.enterprise.entity.ProducerEnterprise;
import com.gkzy.solidwaste.enterprise.service.ProducerEnterpriseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 产生企业控制器
 */
@RestController
@RequestMapping("/api/producer/enterprise")
@RequiredArgsConstructor
public class ProducerController {

    private final ProducerEnterpriseService producerService;

    /** 获取当前企业信息 */
    @GetMapping("/info")
    public Result<ProducerEnterprise> getInfo(@RequestParam Long userId) {
        return Result.ok(producerService.getCurrentEnterprise(userId));
    }

    /** 更新企业信息 */
    @PutMapping("/info")
    public Result<Void> updateInfo(@RequestParam Long userId, @Valid @RequestBody ProducerEnterpriseDTO dto) {
        producerService.updateEnterprise(userId, dto);
        return Result.ok("企业信息更新成功", null);
    }

    /** 查看企业公开信息 */
    @GetMapping("/{id}")
    public Result<ProducerEnterprise> getById(@PathVariable Long id) {
        return Result.ok(producerService.getEnterpriseById(id));
    }
}
