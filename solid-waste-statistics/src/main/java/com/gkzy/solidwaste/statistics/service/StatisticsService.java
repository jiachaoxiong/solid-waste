package com.gkzy.solidwaste.statistics.service;

import com.gkzy.solidwaste.statistics.dto.OverviewVO;
import com.gkzy.solidwaste.statistics.dto.RegionStatsVO;

import java.util.List;
import java.util.Map;

/**
 * 数据统计服务接口
 */
public interface StatisticsService {

    /** 获取平台数据概览 */
    OverviewVO getOverview();

    /** 获取京津冀三地区域统计 */
    List<RegionStatsVO> getRegionStats();

    /** 获取固废分类统计 */
    List<Map<String, Object>> getCategoryStats();

    /** 获取企业排名（按处置量） */
    List<Map<String, Object>> getEnterpriseRanking();
}
