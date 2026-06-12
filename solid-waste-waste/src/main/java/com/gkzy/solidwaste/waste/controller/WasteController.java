package com.gkzy.solidwaste.waste.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gkzy.solidwaste.common.PageResult;
import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.waste.dto.WasteDetailVO;
import com.gkzy.solidwaste.waste.dto.WastePublishDTO;
import com.gkzy.solidwaste.waste.dto.WasteQueryDTO;
import com.gkzy.solidwaste.waste.entity.WasteCategory;
import com.gkzy.solidwaste.waste.entity.WasteInfo;
import com.gkzy.solidwaste.waste.mapper.WasteCategoryMapper;
import com.gkzy.solidwaste.waste.service.WasteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 固废管理控制器
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class WasteController {

    private final WasteService wasteService;
    private final WasteCategoryMapper wasteCategoryMapper;

    // ===== 产生企业端 =====

    /** 发布固废信息 */
    @PostMapping("/producer/waste/publish")
    public Result<Void> publish(@RequestParam Long producerId, @Valid @RequestBody WastePublishDTO dto) {
        wasteService.publish(producerId, dto);
        return Result.ok("固废信息发布成功", null);
    }

    /** 修改固废信息 */
    @PutMapping("/producer/waste/{wasteId}")
    public Result<Void> update(@PathVariable Long wasteId, @Valid @RequestBody WastePublishDTO dto) {
        wasteService.update(wasteId, dto);
        return Result.ok("固废信息修改成功", null);
    }

    /** 下架固废信息 */
    @DeleteMapping("/producer/waste/{wasteId}")
    public Result<Void> offline(@PathVariable Long wasteId) {
        wasteService.offline(wasteId);
        return Result.ok("固废信息已下架", null);
    }

    /** 查询我的固废列表 */
    @GetMapping("/producer/waste/list")
    public Result<PageResult<WasteInfo>> listByProducer(
            @RequestParam Long producerId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(wasteService.queryByProducer(producerId, page, size));
    }

    // ===== 公开接口 =====

    /** 固废信息公开列表（多维筛选） */
    @GetMapping("/public/waste/list")
    public Result<PageResult<WasteDetailVO>> publicList(@Valid WasteQueryDTO query) {
        // 公开接口只显示待处置的固废
        query.setStatus(1);
        return Result.ok(wasteService.queryList(query));
    }

    /** 固废公开详情 */
    @GetMapping("/public/waste/{wasteId}")
    public Result<WasteDetailVO> publicDetail(@PathVariable Long wasteId) {
        return Result.ok(wasteService.getDetail(wasteId));
    }

    /** 获取固废分类树（公开） */
    @GetMapping("/public/category/tree")
    public Result<List<Map<String, Object>>> categoryTree() {
        List<WasteCategory> all = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder));
        return Result.ok(buildTree(all, 0L));
    }

    // ===== 管理端：分类管理 =====

    /** 分类列表 */
    @GetMapping("/admin/category/list")
    public Result<List<WasteCategory>> adminCategoryList() {
        return Result.ok(wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder)));
    }

    /** 新增分类 */
    @PostMapping("/admin/category")
    public Result<Void> adminCategoryAdd(@RequestBody WasteCategory category) {
        wasteCategoryMapper.insert(category);
        return Result.ok("分类添加成功", null);
    }

    /** 修改分类 */
    @PutMapping("/admin/category/{id}")
    public Result<Void> adminCategoryUpdate(@PathVariable Long id, @RequestBody WasteCategory category) {
        category.setId(id);
        wasteCategoryMapper.updateById(category);
        return Result.ok("分类修改成功", null);
    }

    /** 删除分类（同时删除子分类） */
    @DeleteMapping("/admin/category/{id}")
    public Result<Void> adminCategoryDelete(@PathVariable Long id) {
        List<WasteCategory> children = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, id));
        for (WasteCategory child : children) {
            wasteCategoryMapper.deleteById(child.getId());
        }
        wasteCategoryMapper.deleteById(id);
        return Result.ok("分类已删除", null);
    }

    /** 递归构建分类树 */
    private List<Map<String, Object>> buildTree(List<WasteCategory> all, Long parentId) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        for (WasteCategory c : all) {
            if (c.getParentId().equals(parentId)) {
                Map<String, Object> node = new LinkedHashMap<>();
                node.put("id", c.getId());
                node.put("name", c.getCategoryName());
                node.put("code", c.getCategoryCode());
                node.put("description", c.getDescription());
                node.put("sortOrder", c.getSortOrder());
                List<Map<String, Object>> children = buildTree(all, c.getId());
                if (!children.isEmpty()) {
                    node.put("children", children);
                }
                nodes.add(node);
            }
        }
        return nodes;
    }
}
