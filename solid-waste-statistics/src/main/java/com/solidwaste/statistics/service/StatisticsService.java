package com.solidwaste.statistics.service;

import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;

import java.util.List;
import java.util.Map;

/**
 * 数据统计服务接口
 * <p>
 * 提供多维度统计分析，包括平台概览、区域对比、分类统计和企业排名。
 * 数据来源包括产生企业表、处置企业表、固废信息表和处置订单表。
 *
 * @author solid-waste
 */
public interface StatisticsService {

    /**
     * 获取平台数据概览
     * <p>
     * 汇总企业总数、固废发布数、累计处置量、资源化利用率等关键指标。
     *
     * @return 平台概览VO
     */
    OverviewVO getOverview();

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 按北京、天津、河北三个区域分别统计企业数、固废量、处置量和处置率。
     *
     * @return 区域统计数据列表
     */
    List<RegionStatsVO> getRegionStats();

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，包含子分类明细数据。
     *
     * @return 分类统计数据，嵌套结构
     */
    List<Map<String, Object>> getCategoryStats();

    /**
     * 获取企业排名
     * <p>
     * 按完成订单数降序排列，展示处置企业的综合排名。
     *
     * @return 企业排名列表
     */
    List<Map<String, Object>> getEnterpriseRanking();
}
