package com.gkzy.solidwaste.statistics.controller;

import com.gkzy.solidwaste.common.Result;
import com.gkzy.solidwaste.statistics.dto.OverviewVO;
import com.gkzy.solidwaste.statistics.dto.RegionStatsVO;
import com.gkzy.solidwaste.statistics.service.StatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 数据统计控制器
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsService statisticsService;

    /** 平台数据概览（前台展示） */
    @GetMapping("/public/statistics/overview")
    public Result<OverviewVO> overview() {
        return Result.ok(statisticsService.getOverview());
    }

    /** 京津冀三地区域统计 */
    @GetMapping("/public/statistics/region")
    public Result<List<RegionStatsVO>> regionStats() {
        return Result.ok(statisticsService.getRegionStats());
    }

    /** 固废分类统计 */
    @GetMapping("/public/statistics/category")
    public Result<List<Map<String, Object>>> categoryStats() {
        return Result.ok(statisticsService.getCategoryStats());
    }

    /** 企业排名 */
    @GetMapping("/public/statistics/ranking")
    public Result<List<Map<String, Object>>> ranking() {
        return Result.ok(statisticsService.getEnterpriseRanking());
    }
}
