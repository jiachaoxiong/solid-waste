package com.solidwaste.statistics.controller;

import com.solidwaste.common.Result;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 数据统计控制器
 * <p>
 * 提供平台的公开统计接口，包括：
 * <ul>
 *   <li>平台数据概览：企业总数、固废数量、处置量、资源化利用率</li>
 *   <li>京津冀区域统计：北京、天津、河北三地的固废数据对比</li>
 *   <li>固废分类统计：按固废分类维度的数量分布</li>
 *   <li>处置企业排名：按完成订单数和处置量排名</li>
 * </ul>
 * 所有接口均为公开接口，无需认证。
 *
 * @author solid-waste
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsService statisticsService;

    /**
     * 获取平台数据概览
     * <p>
     * 包含累计企业数、固废发布总数、累计处置量、资源化利用率、
     * 本月新增固废数、本月完成订单数等关键指标。
     *
     * @return 平台概览数据
     */
    @GetMapping("/public/statistics/overview")
    public Result<OverviewVO> overview() {
        return Result.ok(statisticsService.getOverview());
    }

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 分别统计北京、天津、河北三个区域的企业数量、固废发布量、
     * 处置量和处置率，用于区域对比分析。
     *
     * @return 三地区域统计数据列表
     */
    @GetMapping("/public/statistics/region")
    public Result<List<RegionStatsVO>> regionStats() {
        return Result.ok(statisticsService.getRegionStats());
    }

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，包含分类名称、固废数量、总量，以及子分类明细。
     *
     * @return 分类统计数据，嵌套包含子分类信息
     */
    @GetMapping("/public/statistics/category")
    public Result<List<Map<String, Object>>> categoryStats() {
        return Result.ok(statisticsService.getCategoryStats());
    }

    /**
     * 获取处置企业排名
     * <p>
     * 按完成订单数降序排列，包含企业名称、城市、完成订单数、
     * 总处置量和平均评分。
     *
     * @return 企业排名列表
     */
    @GetMapping("/public/statistics/ranking")
    public Result<List<Map<String, Object>>> ranking() {
        return Result.ok(statisticsService.getEnterpriseRanking());
    }
}
