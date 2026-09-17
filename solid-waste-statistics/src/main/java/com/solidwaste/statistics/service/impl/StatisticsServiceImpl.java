package com.solidwaste.statistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.solidwaste.disposal.entity.DisposalOrder;
import com.solidwaste.disposal.mapper.DisposalOrderMapper;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import com.solidwaste.waste.entity.WasteCategory;
import com.solidwaste.waste.entity.WasteInfo;
import com.solidwaste.waste.mapper.WasteCategoryMapper;
import com.solidwaste.waste.mapper.WasteInfoMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 数据统计服务实现
 * <p>
 * 提供平台多维度数据统计分析功能：
 * <ul>
 *   <li>概览统计：汇总企业数、固废数、处置量、利用率、本月新增</li>
 *   <li>区域统计：按北京、天津、河北三个区域对比分析</li>
 *   <li>分类统计：按固废一级分类汇总，包含子分类明细</li>
 *   <li>企业排名：按完成订单数降序排列处置企业</li>
 * </ul>
 *
 * @author solid-waste
 */
@Service
@RequiredArgsConstructor
public class StatisticsServiceImpl implements StatisticsService {

    private final ProducerEnterpriseMapper producerMapper;
    private final DisposerEnterpriseMapper disposerMapper;
    private final WasteInfoMapper wasteInfoMapper;
    private final WasteCategoryMapper wasteCategoryMapper;
    private final DisposalOrderMapper orderMapper;

    /**
     * 获取平台数据概览
     * <p>
     * 统计以下指标：
     * <ul>
     *   <li>产生企业和处置企业总数</li>
     *   <li>累计发布固废数量</li>
     *   <li>累计处置量：汇总所有已完成订单（status=5）的处置量</li>
     *   <li>资源化利用率：已处置固废数（status=3）/ 总发布数 × 100%</li>
     *   <li>本月新增固废数和本月完成订单数</li>
     * </ul>
     *
     * @return 平台概览数据
     */
    @Override
    public OverviewVO getOverview() {
        OverviewVO vo = new OverviewVO();
        // 统计企业总数
        vo.setTotalProducers(producerMapper.selectCount(null));
        vo.setTotalDisposers(disposerMapper.selectCount(null));
        vo.setTotalWastePublished(wasteInfoMapper.selectCount(null));

        // 累计处置量：统计已完成订单的处置量
        LambdaQueryWrapper<DisposalOrder> completedOrderWrapper = new LambdaQueryWrapper<>();
        completedOrderWrapper.eq(DisposalOrder::getStatus, 5); // 状态5=已完成
        List<DisposalOrder> completedOrders = orderMapper.selectList(completedOrderWrapper);
        double totalQty = completedOrders.stream()
                .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                .sum();
        vo.setTotalDisposalQuantity(totalQty);

        // 资源化利用率：已处置(status=3)固废数 / 总发布数 × 100%
        LambdaQueryWrapper<WasteInfo> disposedWrapper = new LambdaQueryWrapper<>();
        disposedWrapper.eq(WasteInfo::getStatus, 3); // 状态3=已处置
        Long disposedCount = wasteInfoMapper.selectCount(disposedWrapper);
        if (vo.getTotalWastePublished() > 0) {
            vo.setRecyclingRate(disposedCount.doubleValue() / vo.getTotalWastePublished() * 100);
        } else {
            vo.setRecyclingRate(0.0);
        }

        // 本月新增固废：使用MySQL DATE_FORMAT函数按月筛选
        LambdaQueryWrapper<WasteInfo> monthWrapper = new LambdaQueryWrapper<>();
        monthWrapper.apply("DATE_FORMAT(create_time,'%Y%m') = DATE_FORMAT(CURDATE(),'%Y%m')");
        vo.setNewWasteThisMonth(wasteInfoMapper.selectCount(monthWrapper));

        // 本月完成订单：按完成时间的月份筛选
        LambdaQueryWrapper<DisposalOrder> orderMonthWrapper = new LambdaQueryWrapper<>();
        orderMonthWrapper.eq(DisposalOrder::getStatus, 5);
        orderMonthWrapper.apply("DATE_FORMAT(complete_time,'%Y%m') = DATE_FORMAT(CURDATE(),'%Y%m')");
        vo.setCompletedOrdersThisMonth(orderMapper.selectCount(orderMonthWrapper));

        return vo;
    }

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 分别统计北京、天津、河北三个区域：
     * <ul>
     *   <li>产生企业和处置企业数量</li>
     *   <li>固废发布数量和总量（吨）</li>
     *   <li>已处置量和处置率（处置量/总量 × 100%）</li>
     * </ul>
     *
     * @return 三地区域统计列表
     */
    @Override
    public List<RegionStatsVO> getRegionStats() {
        String[] regions = {"北京", "天津", "河北"};
        List<WasteInfo> allWaste = wasteInfoMapper.selectList(null);
        List<DisposalOrder> completedOrders = orderMapper.selectList(
                new LambdaQueryWrapper<DisposalOrder>().eq(DisposalOrder::getStatus, 5));

        List<RegionStatsVO> stats = new ArrayList<>();
        for (String region : regions) {
            RegionStatsVO vo = new RegionStatsVO();
            vo.setRegionName(region);

            // 统计产生企业数
            LambdaQueryWrapper<ProducerEnterprise> pWrapper = new LambdaQueryWrapper<>();
            pWrapper.eq(ProducerEnterprise::getProvince, region);
            vo.setProducerCount(producerMapper.selectCount(pWrapper));

            // 统计处置企业数
            LambdaQueryWrapper<DisposerEnterprise> dWrapper = new LambdaQueryWrapper<>();
            dWrapper.eq(DisposerEnterprise::getProvince, region);
            vo.setDisposerCount(disposerMapper.selectCount(dWrapper));

            // 统计固废数和总量
            List<Long> regionProducerIds = producerMapper.selectList(
                    new LambdaQueryWrapper<ProducerEnterprise>().eq(ProducerEnterprise::getProvince, region))
                    .stream().map(ProducerEnterprise::getId).collect(Collectors.toList());
            List<WasteInfo> regionWaste = allWaste.stream()
                    .filter(w -> regionProducerIds.contains(w.getProducerId()))
                    .collect(Collectors.toList());
            vo.setWasteCount((long) regionWaste.size());
            vo.setTotalQuantity(BigDecimal.valueOf(
                    regionWaste.stream().mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum()));

            // 已处置量
            double disposedQty = completedOrders.stream()
                    .filter(o -> regionProducerIds.contains(o.getProducerId()))
                    .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                    .sum();
            vo.setDisposedQuantity(BigDecimal.valueOf(disposedQty));
            if (vo.getTotalQuantity() != null && vo.getTotalQuantity().doubleValue() > 0) {
                vo.setDisposalRate(disposedQty / vo.getTotalQuantity().doubleValue() * 100);
            } else {
                vo.setDisposalRate(0.0);
            }
            stats.add(vo);
        }
        return stats;
    }

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，统计每个分类下的固废数量和总量。
     * 返回嵌套结构，每个一级分类包含其子分类的明细数据。
     *
     * @return 分类统计列表，每个元素包含categoryName、categoryCode、wasteCount、totalQuantity和children子分类
     */
    @Override
    public List<Map<String, Object>> getCategoryStats() {
        List<Map<String, Object>> result = new ArrayList<>();
        // 获取所有一级分类
        List<WasteCategory> parents = wasteCategoryMapper.selectList(
                new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, 0));
        List<WasteInfo> allWaste = wasteInfoMapper.selectList(null);

        for (WasteCategory parent : parents) {
            Map<String, Object> parentMap = new LinkedHashMap<>();
            parentMap.put("categoryName", parent.getCategoryName());
            parentMap.put("categoryCode", parent.getCategoryCode());

            // 统计该一级分类下所有子分类的固废总数
            List<Long> childIds = wasteCategoryMapper.selectList(
                    new LambdaQueryWrapper<WasteCategory>().eq(WasteCategory::getParentId, parent.getId()))
                    .stream().map(WasteCategory::getId).collect(Collectors.toList());
            childIds.add(parent.getId()); // 也包含一级分类ID（以防有固废直接关联一级分类）

            long count = allWaste.stream().filter(w -> childIds.contains(w.getCategoryId())).count();
            double qty = allWaste.stream().filter(w -> childIds.contains(w.getCategoryId()))
                    .mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum();
            parentMap.put("wasteCount", count);
            parentMap.put("totalQuantity", BigDecimal.valueOf(qty));

            // 子分类明细
            List<Map<String, Object>> children = new ArrayList<>();
            for (Long childId : childIds) {
                if (childId.equals(parent.getId())) continue;
                WasteCategory child = wasteCategoryMapper.selectById(childId);
                long childCount = allWaste.stream().filter(w -> w.getCategoryId().equals(childId)).count();
                double childQty = allWaste.stream().filter(w -> w.getCategoryId().equals(childId))
                        .mapToDouble(w -> w.getQuantity() != null ? w.getQuantity().doubleValue() : 0).sum();
                if (childCount > 0) {
                    Map<String, Object> childMap = new LinkedHashMap<>();
                    childMap.put("categoryName", child.getCategoryName());
                    childMap.put("categoryCode", child.getCategoryCode());
                    childMap.put("wasteCount", childCount);
                    childMap.put("totalQuantity", BigDecimal.valueOf(childQty));
                    children.add(childMap);
                }
            }
            parentMap.put("children", children);
            result.add(parentMap);
        }
        return result;
    }

    /**
     * 获取处置企业排名
     * <p>
     * 按完成订单数降序排列。每个企业包含：
     * <ul>
     *   <li>enterpriseId / enterpriseName / city：企业基本信息</li>
     *   <li>completedOrders：已完成订单数</li>
     *   <li>totalDisposalQuantity：总处置量（吨）</li>
     *   <li>avgRating：平均评分（保留一位小数）</li>
     * </ul>
     *
     * @return 企业排名列表，按完成订单数降序
     */
    @Override
    public List<Map<String, Object>> getEnterpriseRanking() {
        List<Map<String, Object>> result = new ArrayList<>();
        List<DisposerEnterprise> disposers = disposerMapper.selectList(null);
        List<DisposalOrder> allOrders = orderMapper.selectList(null);

        for (DisposerEnterprise d : disposers) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("enterpriseId", d.getId());
            map.put("enterpriseName", d.getEnterpriseName());
            map.put("city", d.getCity());

            // 已完成订单数
            long completedCount = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5)
                    .count();
            map.put("completedOrders", completedCount);

            // 总处置量
            double totalQty = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5)
                    .mapToDouble(o -> o.getAgreedQuantity() != null ? o.getAgreedQuantity().doubleValue() : 0)
                    .sum();
            map.put("totalDisposalQuantity", BigDecimal.valueOf(totalQty));

            // 平均评分
            double avgRating = allOrders.stream()
                    .filter(o -> o.getDisposerId().equals(d.getId()) && o.getStatus() == 5 && o.getRating() != null)
                    .mapToInt(DisposalOrder::getRating)
                    .average().orElse(0);
            map.put("avgRating", Math.round(avgRating * 10) / 10.0);

            result.add(map);
        }
        // 按完成订单数降序排列
        result.sort((a, b) -> Long.compare(
                (Long) b.get("completedOrders"),
                (Long) a.get("completedOrders")));
        return result;
    }
}
