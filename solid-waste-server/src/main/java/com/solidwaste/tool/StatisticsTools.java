package com.solidwaste.tool;

import com.solidwaste.ai.tool.AiTool;
import com.solidwaste.statistics.dto.CityStatsVO;
import com.solidwaste.statistics.dto.OrderTrendVO;
import com.solidwaste.statistics.dto.OverviewVO;
import com.solidwaste.statistics.dto.RegionStatsVO;
import com.solidwaste.statistics.service.StatisticsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 平台统计类 AI 工具 —— 让 AI 智能客服能够回答"平台上有多少固废/企业/订单"这类问题
 * <p>
 * <b>为什么需要它</b>：在此之前 AI 只能检索知识库文档，因此"海淀区有多少工业固废"
 * "这个月有多少订单完成"这类问题一律答不了（要么胡说，要么说不知道），
 * 而平台明明已经有现成的统计接口。本类把 {@link StatisticsService} 暴露成
 * function calling 工具，模型可以自主调用并基于<b>真实数据</b>作答。
 * <p>
 * <b>⚠️ 设计边界（安全，务必严格遵守）</b>：{@code /api/public/ai/chat} 是<b>匿名接口</b>，
 * 任何访客都能触发工具调用，而模型自主决定调用哪个、调用几次。因此：
 * <ul>
 *   <li><b>只暴露平台级聚合数据</b>：本类的每个方法都不接收"用户ID/企业ID"之类的身份参数。
 *       这不是偷懒 —— 匿名调用方没有身份，"我的订单""我企业的固废"这类语义必然串号，
 *       且会把他人数据泄露给任意访客。</li>
 *   <li><b>只读、无副作用</b>：全部方法只查询，不写库、不发消息。
 *       工具调用没有二次确认，模型可以直接触发，写操作等于把副作用交给了模型。</li>
 *   <li><b>不含个人数据</b>：刻意<b>不</b>暴露企业排名（{@code getEnterpriseRanking}）——
 *       它带企业名称、完成单量与评分，属于同行竞争信息，
 *       对一个匿名问答入口没有必要，属于"能不给就不给"。</li>
 * </ul>
 * 若将来要加"我的数据"类工具，必须先让对话接口具备可验证的登录身份，
 * 并把身份作为<b>服务端注入</b>的参数（绝不能让模型或请求体提供）。
 * <p>
 * <b>成本提示</b>：一次提问若触发工具调用，会产生多轮 LLM 请求
 * （模型 → 工具 → 模型…），token 与延迟都高于普通问答。
 * 另外 {@link StatisticsService} 的实现是"取全表后内存聚合"，
 * 每次工具调用都会加载整张表，因此本类不适合被高频轮询。
 * <p>
 * <b>为什么放在 server 模块</b>：AI 模块（{@code solid-waste-ai}）刻意不依赖任何业务模块，
 * 而本类需要同时看到 Spring AI 的 {@code @Tool} 与统计服务；
 * {@code solid-waste-server} 是唯一同时依赖两者的模块。
 * 注册方式是"实现 {@link AiTool} 并声明为 Bean"，{@code AiConfig} 会自动收集，
 * <b>不需要改 AI 模块的任何代码</b>。
 *
 * @see AiTool 工具 SPI 与安全约束
 * @see StatisticsService 数据来源与各指标口径
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StatisticsTools implements AiTool {

    /** 数据统计服务 —— 本类只是它的"AI 可调用外壳"，不含任何聚合逻辑 */
    private final StatisticsService statisticsService;

    /**
     * 查询平台总体数据概览
     * <p>
     * 对应问题类型："平台上总共有多少家企业""累计处置了多少固废""资源化利用率多少"。
     * <p>
     * <b>口径提醒</b>：累计处置量取自已完成订单的约定处置量（吨），
     * 而资源化利用率按固废<b>条数</b>占比计算 —— 两者口径不同，不要互相反推。
     *
     * @return 平台概览（企业总数、固废发布数、累计处置量、资源化利用率、完成率、本月指标等）
     *         <p>
     *         恒为非 null；无数据时计数为 0、比率为 0.0
     */
    @Tool(name = "getPlatformOverview",
            description = "查询平台的总体数据概览：产废企业数、处置企业数、固废发布总数、"
                    + "累计处置量（吨）、资源化利用率、订单完成率，以及本月新增固废与订单数。"
                    + "当用户问『平台上总共有多少…』『完成率是多少』时使用。")
    public OverviewVO getPlatformOverview() {
        log.debug("AI 工具调用: getPlatformOverview");
        return statisticsService.getOverview();
    }

    /**
     * 查询京津冀三地的区域统计
     * <p>
     * 对应问题类型："北京和天津哪个固废多""河北的处置率如何"。
     * <p>
     * <b>口径提醒</b>：地区名是硬编码的"北京/天津/河北"三个值与库中省份字段精确匹配，
     * 因此返回列表<b>固定 3 条</b>；处置率是跨表口径，<b>可能大于 100%</b>，
     * 向用户解释时不要声称"比例一定有上限"。
     *
     * @return 区域统计列表，长度恒为 3，顺序为 北京 → 天津 → 河北
     */
    @Tool(name = "getRegionStats",
            description = "查询北京、天津、河北三个区域的统计数据：各区域的企业数、固废申报量（吨）、"
                    + "处置量（吨）与处置率。固定返回 3 条（北京、天津、河北）。"
                    + "当用户按省市对比固废情况时使用。")
    public List<RegionStatsVO> getRegionStats() {
        log.debug("AI 工具调用: getRegionStats");
        return statisticsService.getRegionStats();
    }

    /**
     * 查询固废分类统计（含子分类明细）
     * <p>
     * 对应问题类型："工业固废有多少""各类固废占比"。
     * <p>
     * <b>口径提醒</b>：统计范围是固废表<b>全部记录</b>（含已下架）；
     * 固废数为 0 的子分类会被过滤掉，因此不能用返回结果枚举完整的分类目录。
     *
     * @return 分类统计（嵌套结构：一级分类 + children 子分类明细）
     *         <p>
     *         每个元素含 categoryName / categoryCode / wasteCount / totalQuantity / children；
     *         无数据时为空列表
     */
    @Tool(name = "getCategoryStats",
            description = "按固废分类统计条数与重量（吨），包含一级分类及其子分类明细。"
                    + "当用户问某类固废（如工业固废、危险废物、建筑垃圾）的数量或占比时使用。")
    public List<Map<String, Object>> getCategoryStats() {
        log.debug("AI 工具调用: getCategoryStats");
        return statisticsService.getCategoryStats();
    }

    /**
     * 查询各城市的固废发布量
     * <p>
     * 对应问题类型："海淀区有多少固废""固废主要集中在哪些城市"。
     * <p>
     * <b>口径提醒</b>：固废表自身没有城市字段，城市是通过<b>产生企业的注册城市</b>
     * 间接归属的；因此企业城市为空时会计入"未知"。
     * 只返回有固废的城市（不补齐空城市）。
     *
     * @return 城市统计列表（按固废数量降序）；无数据时为空列表
     */
    @Tool(name = "getCityStats",
            description = "按城市统计固废发布条数。城市是根据产废企业的注册城市归属的，"
                    + "企业城市缺失时归入『未知』。只返回有固废数据的城市。"
                    + "当用户问某个城市/地区的固废数量或城市分布时使用。")
    public List<CityStatsVO> getCityStats() {
        log.debug("AI 工具调用: getCityStats");
        return statisticsService.getCityStats();
    }

    /**
     * 查询最近若干自然月的订单趋势
     * <p>
     * 对应问题类型："最近半年订单量趋势如何""这个月完成了多少单"。
     * <p>
     * <b>口径提醒</b>：发布量按订单创建时间归属，完成量按完成时间归属 ——
     * 因此某个月"完成量大于发布量"是正常现象（跨月完成的订单），
     * 不要把它解释成数据错误。
     *
     * @param months 回溯月份数（含当月）
     *               <p>
     *               {@code null} 时按 12 个月处理；取值会被服务层夹到 1~24 之间，
     *               因此传入超大值不会拖垮数据库。参数<b>不是必填</b>：
     *               模型未指定时应当能用默认值正常工作。
     * @return 按月升序的趋势列表（无数据的月份补 0，横轴连续）
     */
    @Tool(name = "getOrderTrend",
            description = "查询最近若干自然月的处置订单趋势：每月的发布订单数与完成订单数。"
                    + "months 为回溯月份数（含当月），默认 12，最大 24。"
                    + "当用户问订单/处置量的时间趋势或某个月的数据时使用。")
    public List<OrderTrendVO> getOrderTrend(
            @ToolParam(required = false, description = "回溯的月份数（含当月），默认 12，取值 1~24")
            Integer months) {
        int effective = (months == null) ? 12 : months;
        log.debug("AI 工具调用: getOrderTrend(months={})", effective);
        return statisticsService.getOrderTrend(effective);
    }
}
