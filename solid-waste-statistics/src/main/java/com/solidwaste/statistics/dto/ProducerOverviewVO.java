package com.solidwaste.statistics.dto;

import lombok.Data;

/**
 * 产生企业工作台概览 VO
 * <p>
 * <b>职责</b>：承载「产生企业端 → 工作台」指标卡所需的<b>企业自身口径</b>指标，
 * 由 {@code StatisticsServiceImpl#getProducerOverview(Long)} 组装，
 * 经 {@code GET /api/producer/statistics/overview} 返回给前端。
 * <p>
 * <b>为什么需要它（而不是复用 {@link OverviewVO}）</b>：
 * {@link OverviewVO} 是<b>平台级</b>汇总（全表计数），它被官网首页、管理端看板等
 * 匿名/全局场景使用，语义是"平台上总共有多少"。
 * 但工作台是<b>某个登录企业的个人看板</b>，两者口径根本不同。
 * 历史上工作台直接复用了平台概览，导致一个从未发布过固废的新企业看到
 * 「我的固废 11 条」—— 那是全平台的累计发布数，不是"我的"。
 * 因此这里单独定义一套<b>按当前企业过滤</b>的指标，与平台口径彻底分开。
 * <p>
 * <b>统计口径（改动任一字段前请先对照实现）</b>：
 * <ul>
 *   <li>{@code myWasteCount}：当前企业发布的、<b>未下架</b>的固废条数
 *       （{@code producer_id = 本企业} 且 {@code status != 0}）。
 *       刻意与「我的固废」列表页保持一致 —— 列表页的过滤条件也是 {@code status != 0}，
 *       否则会出现"卡片说 11 条、点进去是 0 条"的自相矛盾。</li>
 *   <li>{@code partnerDisposers}：与本企业<b>有过处置订单往来</b>的处置企业数量
 *       （按 {@code disposer_id} 去重，<b>不含已取消订单</b>）。
 *       注意这是"合作过的"，不是"平台上注册的"，也不是"能处置我这类固废的"。</li>
 * </ul>
 * <p>
 * <b>注意</b>：两个字段在实现中都会被显式赋值，<b>不会为 null</b>；
 * 新企业没有任何固废/订单时返回 {@code 0} 而不是 null —— 前端可以直接渲染。
 * <p>
 * <b>注意</b>：本类是平铺结构，字段名即前端取值 key，<b>新增/改名属于接口契约变更</b>。
 *
 * @author solid-waste
 */
@Data
public class ProducerOverviewVO {

    /**
     * 我的固废条数 —— 当前企业发布的、未下架的固废数量
     * <p>
     * 口径：{@code t_waste_info.producer_id = 当前企业ID} 且 {@code status != 0}，
     * 与「我的固废」列表页一致（已处置(3) 的历史固废仍计入）。
     */
    private Long myWasteCount;

    /**
     * 合作处置企业数 —— 与本企业有过处置订单往来的处置企业数量
     * <p>
     * 口径：{@code t_disposal_order} 中 {@code producer_id = 当前企业ID}
     * 且状态不为「已取消」的订单，按 {@code disposer_id} 去重后的数量。
     */
    private Long partnerDisposers;
}
