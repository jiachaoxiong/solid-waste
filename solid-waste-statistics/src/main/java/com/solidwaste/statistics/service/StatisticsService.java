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
 * <p>
 * <b>设计约定</b>：
 * <ul>
 *   <li>四个方法全部是<b>只读查询、无副作用</b>，实现方不需要事务；
 *       调用方也不应把它们放在写事务里，以免长事务持有连接。</li>
 *   <li>返回结构分两类：概览与区域统计是强类型 DTO
 *       （{@link OverviewVO} / {@link RegionStatsVO}），
 *       分类统计与企业排名则是 {@code List<Map<String, Object>>}，
 *       <b>Map 的 key 名属于前后端隐式契约</b>，编译期无法校验，详见各方法说明。</li>
 *   <li>「重量(吨)」与「条数」两套口径并存：概览的资源化利用率按<b>条数</b>计算，
 *       区域统计的处置率按<b>重量</b>计算，两者不可直接比较。</li>
 *   <li>所有方法<b>不抛业务异常</b>：无数据时返回 0 值对象或空列表，
 *       调用方无需 try-catch，但必须按「空列表」而非 null 判空。</li>
 * </ul>
 * <p>
 * <b>注意</b>：本接口的实现是<b>纯内存聚合</b>（取全表后在 JVM 中 Stream 过滤，没有 GROUP BY），
 * 单次调用会加载整表；看板类高频轮询场景应在<b>调用方之上加缓存</b>，
 * 而不是简单地反复调用。
 *
 * @author solid-waste
 */
public interface StatisticsService {

    /**
     * 获取平台数据概览
     * <p>
     * 汇总企业总数、固废发布数、累计处置量、资源化利用率等关键指标。
     * <p>
     * <b>注意</b>：累计处置量取自已完成订单的「约定处置量」（单位吨），
     * 而资源化利用率按固废<b>条数</b>占比计算，两者口径不同，不要互相校验或反推。
     * <p>
     * <b>注意</b>：本月指标使用数据库的当前月份判断，
     * 结果受<b>数据库服务器时区</b>影响，与应用时区不一致时月初/月末会有一天的偏差。
     *
     * @return 平台概览VO，所有字段均已赋值（无数据时计数为 0、比率为 0.0），<b>不会为 null</b>
     */
    OverviewVO getOverview();

    /**
     * 获取京津冀三地区域统计
     * <p>
     * 按北京、天津、河北三个区域分别统计企业数、固废量、处置量和处置率。
     * <p>
     * <b>注意</b>：地区名是<b>硬编码</b>的三个值，与库中 province 字段精确匹配，
     * 库中写法不同则该地区指标全为 0；返回列表<b>固定 3 条且顺序固定</b>。
     * <p>
     * <b>注意</b>：处置率是「订单约定处置量 ÷ 固废申报总量」的跨表口径，<b>可能大于 100%</b>。
     *
     * @return 区域统计数据列表，长度恒为 3，顺序为 北京 → 天津 → 河北；<b>不会为 null</b>
     */
    List<RegionStatsVO> getRegionStats();

    /**
     * 获取固废分类统计
     * <p>
     * 按一级分类汇总，包含子分类明细数据。
     * <p>
     * <b>返回结构（Map 的 key 约定，前端按此取值，改名属破坏性变更）</b>：
     * <pre>
     * [ { "categoryName": 一级分类名, "categoryCode": 一级分类编码,
     *     "wasteCount": 含子分类的固废条数, "totalQuantity": 含子分类的总重(吨),
     *     "children": [ { "categoryName", "categoryCode", "wasteCount", "totalQuantity" } ] } ]
     * </pre>
     * <b>注意</b>：{@code children} 中的元素<b>没有</b>嵌套的 {@code children} 键；
     * 固废数为 0 的子分类会被<b>过滤掉</b>，因此 children 不能用来枚举分类目录；
     * 而一级分类<b>不做过滤</b>，即使为 0 也会返回 —— 两者处理方式不一致。
     * <p>
     * <b>注意</b>：统计范围是固废表的<b>全部记录</b>（不限状态），已下架固废同样计入。
     *
     * @return 分类统计数据（嵌套结构），元素为 key 顺序固定的 Map；
     *         无一级分类时返回<b>空列表</b>（不是 null）
     */
    List<Map<String, Object>> getCategoryStats();

    /**
     * 获取企业排名
     * <p>
     * 按完成订单数降序排列，展示处置企业的综合排名。
     * <p>
     * <b>返回结构（Map 的 key 约定）</b>：{@code enterpriseId}、{@code enterpriseName}、
     * {@code city}、{@code completedOrders}（Long，排序键）、
     * {@code totalDisposalQuantity}（BigDecimal，吨）、{@code avgRating}（Double，1 位小数）。
     * <p>
     * <b>注意</b>：<b>全部处置企业都会上榜</b>，完成 0 单的企业排在最后，不做 TopN 截断；
     * 排序只按完成订单数，并列时顺序无业务含义。
     * <p>
     * <b>注意</b>：{@code avgRating} 只对「已完成且已评价」的订单求平均，
     * 其分母与 {@code completedOrders} <b>不一致</b>，不能理解为「全部订单的平均分」。
     *
     * @return 企业排名列表，按完成订单数降序；无处置企业时返回<b>空列表</b>（不是 null）
     */
    List<Map<String, Object>> getEnterpriseRanking();
}
