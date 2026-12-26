package com.solidwaste.statistics.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 平台数据概览VO
 * <p>
 * <b>职责</b>：承载「数据概览」看板（首页指标卡）所需的全部顶层指标，
 * 由 {@code StatisticsServiceImpl#getOverview()} 一次性组装，
 * 经 {@code GET /api/public/statistics/overview} 原样返回给前端。
 * 本类只做数据承载，<b>不含任何计算逻辑</b>，所有指标的口径都在 Service 层决定。
 * <p>
 * <b>统计口径（与实现强绑定，改动任一字段前请先对照实现）</b>：
 * <ul>
 *   <li>{@code totalProducers} / {@code totalDisposers}：产生企业表、处置企业表的<b>全表计数</b>，
 *       既不区分企业状态，也不要求该企业发布过固废，语义是「平台入驻企业总数」。</li>
 *   <li>{@code totalWastePublished}：固废表全表计数，<b>包含已下架(0)</b>等所有状态的记录，
 *       语义是「累计发布过多少条固废」而不是「当前市场在售多少条」。</li>
 *   <li>{@code totalDisposalQuantity}：<b>已完成订单</b>（status=5）的 {@code agreedQuantity} 求和，
 *       取的是接单时的「约定处置量」而非实际过磅量；单位为<b>吨</b>。</li>
 *   <li>{@code recyclingRate}：已处置固废数（status=3）÷ 累计发布固废数 × 100，
 *       分子分母都按<b>固废条数</b>统计，属于「条数口径」而非「重量口径」。</li>
 *   <li>{@code newWasteThisMonth} / {@code completedOrdersThisMonth}：分别按固废的 {@code create_time}
 *       与订单的 {@code complete_time} 落在<b>数据库服务器当前自然月</b>内来过滤，
 *       注意后者统计的是「本月完成的订单」而不是「本月创建的订单」。</li>
 *   <li>{@code completionRate}：已完成订单数 ÷ 订单全表计数 × 100，<b>分母含已取消订单</b>。</li>
 * </ul>
 * <p>
 * <b>注意</b>：所有字段在实现中都会被显式赋值，<b>不会为 null</b>；
 * 分母为 0（平台无任何固废）时比率字段返回 {@code 0.0}，不会出现 null 或 NaN。
 * <p>
 * <b>注意</b>：本类是平铺结构，字段名即前端取值 key，<b>新增/改名属于接口契约变更</b>，
 * 需要与前端同步；若只想加指标而不破坏旧前端，应新增字段而不是替换现有字段。
 * <p>
 * <b>可序列化约定（本次新增）</b>：本类会被 {@code @Cacheable} 缓存到 Redis，
 * 而 Spring 的 RedisCache 默认用 <b>JDK 序列化</b>存对象，因此必须实现 {@link Serializable}
 * 并<b>显式声明 {@code serialVersionUID}</b>。
 * <p>
 * <b>为什么必须显式声明</b>：不声明时 UID 由编译器按字段签名计算 —— 给本类加一个字段
 * （新增指标是这类 VO 的常见演进）就会让 UID 变化，历史缓存值全部反序列化失败。
 * 本项目已在 2026-09-26 因此类事故导致「企业信息」接口持续 500（见 {@code CacheConfig} 类注释）。
 * 显式声明后加字段不会破坏存量缓存（旧缓存反序列化时新字段为默认值）。
 */
@Data
public class OverviewVO implements Serializable {

    /**
     * 显式序列化版本号 —— 加字段时<b>不要</b>改它，否则存量缓存会全部失效
     */
    private static final long serialVersionUID = 1L;

    /** 产生企业总数 */
    private Long totalProducers;

    /** 处置企业总数 */
    private Long totalDisposers;

    /** 累计发布固废数 */
    private Long totalWastePublished;

    /** 累计处置量(吨) */
    private Double totalDisposalQuantity;

    /** 资源化利用率(%) */
    private Double recyclingRate;

    /** 本月新增固废数 */
    private Long newWasteThisMonth;

    /** 本月完成订单数 */
    private Long completedOrdersThisMonth;

    /**
     * 订单完成率(%) —— 已完成订单数 ÷ 全部订单数 × 100
     * <p>
     * <b>口径</b>：分母是订单表<b>全表计数</b>（含已取消 6），与 {@code recyclingRate} 的
     * "全量做分母"风格一致；分子是状态为「已完成(5)」的订单数。
     * <p>
     * <b>为什么补这个字段</b>：前端的「数据大屏」一直显示「订单完成率 0.0%」，
     * 因为页面读的是 {@code res.data.completionRate}，而本类<b>从来没有这个字段</b> ——
     * 读不到的字段不会报错，只会安静地变成 {@code undefined}，再被 {@code || 0} 兜成 0.0%。
     * 属于本工程反复出现的「字段错配」类缺陷（见账本第 35 条），
     * 现已纳入前端字段契约测试的强制校验范围。
     */
    private Double completionRate;
}
