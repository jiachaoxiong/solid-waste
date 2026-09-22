package com.solidwaste.waste.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.common.PageResult;
import com.solidwaste.common.util.PageUtils;
import com.solidwaste.common.Result;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.service.ProducerEnterpriseService;
import com.solidwaste.waste.dto.WasteDetailVO;
import com.solidwaste.waste.dto.WastePublishDTO;
import com.solidwaste.waste.dto.WasteQueryDTO;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.service.WasteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 固废管理控制器
 * <p>
 * 负责固废信息的全生命周期管理，包括：
 * <ul>
 *   <li>产生企业端：固废信息的发布、修改、下架、查询</li>
 *   <li>公开接口：固废市场浏览、详情查看、分类树获取</li>
 *   <li>管理端：固废分类的增删改查</li>
 * </ul>
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class WasteController {

    private final WasteService wasteService;
    private final WasteCategoryMapper wasteCategoryMapper;

    /**
     * 产生企业服务 —— 用于把 JWT 中的 userId 解析为产生企业ID
     */
    private final ProducerEnterpriseService producerEnterpriseService;

    /**
     * 解析当前登录用户绑定的产生企业ID
     * <p>
     * waste_info.producer_id 存的是<b>企业ID</b>，而 JWT 中只有 userId，必须转换；
     * 转换基于服务端解析出的身份，客户端无法伪造。
     *
     * @return 当前登录用户对应的产生企业ID
     */
    private Long currentProducerEnterpriseId() {
        return producerEnterpriseService.getCurrentEnterprise(CurrentUserUtil.getUserId()).getId();
    }

    // ===== 产生企业端 =====

    /**
     * 产生企业发布固废信息
     * <p>
     * 将固废信息发布到平台市场，供处置企业浏览和接单。
     * 发布后固废状态自动设为「待处置」。发布者身份取自 JWT，
     * <b>不接受客户端传入 producerId</b>，否则可冒用他人企业名义发布固废。
     *
     * @param dto 固废发布请求体，包含分类、名称、数量、存放地址等
     * @return 操作结果
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @PostMapping("/producer/waste/publish")
    public Result<Void> publish(@Valid @RequestBody WastePublishDTO dto) {
        wasteService.publish(currentProducerEnterpriseId(), dto);
        return Result.ok("固废信息发布成功", null);
    }

    /**
     * 产生企业修改固废信息
     * <p>
     * 仅允许修改未确认处置方案的固废信息。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @param dto     修改后的固废信息
     * @return 操作结果
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @PutMapping("/producer/waste/{wasteId}")
    public Result<Void> update(@PathVariable Long wasteId, @Valid @RequestBody WastePublishDTO dto) {
        wasteService.update(wasteId, CurrentUserUtil.getUserId(), dto);
        return Result.ok("固废信息修改成功", null);
    }

    /**
     * 产生企业下架固废信息
     * <p>
     * 将固废状态设为「已下架」，下架后不再在公开市场展示。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @return 操作结果
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @DeleteMapping("/producer/waste/{wasteId}")
    public Result<Void> offline(@PathVariable Long wasteId) {
        wasteService.offline(wasteId, CurrentUserUtil.getUserId());
        return Result.ok("固废信息已下架", null);
    }

    /**
     * 产生企业查询自己发布的固废列表
     * <p>
     * 支持分页查询，排除已下架的固废。查询范围限定为 JWT 身份对应的企业，
     * <b>不接受客户端传入 producerId</b>（否则可枚举他人固废）。
     *
     * @param page 当前页码，默认第1页
     * @param size 每页大小，默认10条
     * @return 分页结果，包含固废信息列表
     */
    @PreAuthorize("hasRole('PRODUCER')")
    @GetMapping("/producer/waste/list")
    public Result<PageResult<WasteInfo>> listByProducer(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return Result.ok(wasteService.queryByProducer(currentProducerEnterpriseId(),
                PageUtils.normalizePage(page), PageUtils.normalizeSize(size)));
    }

    // ===== 公开接口 =====

    /**
     * 固废信息公开列表（多维筛选）
     * <p>
     * 公开市场接口，任何人都可以浏览。仅展示状态为「待处置」的固废。
     * 支持按名称、分类、城市、危害等级等维度筛选。
     *
     * @param query 查询条件，包含分页参数和筛选条件
     * @return 分页结果，包含固废详情（含企业名称、分类名称）
     */
    @GetMapping("/public/waste/list")
    public Result<PageResult<WasteDetailVO>> publicList(@Valid WasteQueryDTO query) {
        // 公开接口只显示待处置的固废，强制设置状态为1
        query.setStatus(1);
        // 分页参数统一归一化，避免 size 过大拖垮查询
        query.setPage(PageUtils.normalizePage(query.getPage()));
        query.setSize(PageUtils.normalizeSize(query.getSize()));
        return Result.ok(wasteService.queryList(query));
    }

    /**
     * 固废公开详情
     * <p>
     * 查看指定固废的详细信息，包括产生企业信息和分类信息。
     *
     * @param wasteId 固废信息ID（路径参数）
     * @return 固废详情VO，包含企业名称、分类名称、地址坐标等
     */
    @GetMapping("/public/waste/{wasteId}")
    public Result<WasteDetailVO> publicDetail(@PathVariable Long wasteId) {
        return Result.ok(wasteService.getDetail(wasteId));
    }

    /**
     * 获取固废分类树（公开接口）
     * <p>
     * 返回嵌套的树形结构，前端用于分类筛选的下拉菜单或级联选择器。
     * 按排序字段升序排列。
     *
     * @return 分类树结构，每层包含id、name、code、子分类children
     */
    @GetMapping("/public/category/tree")
    public Result<List<Map<String, Object>>> categoryTree() {
        // 查询所有分类并排序，使用LambdaQueryWrapper按sortOrder升序
        List<WasteCategory> all = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder));
        // 递归构建树形结构，从parentId=0（一级分类）开始
        return Result.ok(buildTree(all, 0L));
    }

    // ===== 管理端：分类管理 =====

    /**
     * 管理端：获取分类列表
     * <p>
     * 返回扁平列表（非树形），用于后台管理表格展示。
     *
     * @return 所有分类列表，按排序字段升序
     */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/category/list")
    public Result<List<WasteCategory>> adminCategoryList() {
        return Result.ok(wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().orderByAsc(WasteCategory::getSortOrder)));
    }

    /**
     * 管理端：新增固废分类
     *
     * @param category 分类实体，包含名称、编码、父级ID、描述等
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/admin/category")
    public Result<Void> adminCategoryAdd(@RequestBody WasteCategory category) {
        wasteCategoryMapper.insert(category);
        return Result.ok("分类添加成功", null);
    }

    /**
     * 管理端：修改固废分类
     *
     * @param id       分类ID（路径参数）
     * @param category 修改后的分类信息
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/admin/category/{id}")
    public Result<Void> adminCategoryUpdate(@PathVariable Long id, @RequestBody WasteCategory category) {
        category.setId(id);
        wasteCategoryMapper.updateById(category);
        return Result.ok("分类修改成功", null);
    }

    /**
     * 管理端：删除固废分类（级联删除子分类）
     * <p>
     * 先删除该分类下的所有子分类，再删除当前分类。
     * 注意：不校验该分类下是否还有固废数据。
     *
     * @param id 分类ID（路径参数）
     * @return 操作结果
     */
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/category/{id}")
    public Result<Void> adminCategoryDelete(@PathVariable Long id) {
        // 查询所有子分类
        List<WasteCategory> children = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, id));
        // 先删除子分类
        for (WasteCategory child : children) {
            wasteCategoryMapper.deleteById(child.getId());
        }
        // 再删除当前分类
        wasteCategoryMapper.deleteById(id);
        return Result.ok("分类已删除", null);
    }

    /**
     * 递归构建分类树结构
     * <p>
     * 将扁平的分类列表转换为嵌套的树形结构，前端用于级联选择器或树形菜单展示。
     *
     * @param all      所有分类的扁平列表
     * @param parentId 当前层级的父分类ID，0表示根节点
     * @return 当前层级下的分类节点列表，包含id、name、code、description、sortOrder及子节点children
     */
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
