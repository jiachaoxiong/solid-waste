package com.solidwaste.statistics.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 订单趋势VO —— 某一个自然月的订单量
 * <p>
 * <b>职责</b>：描述「某个月发布/完成了多少订单」，是
 * {@code StatisticsServiceImpl#getOrderTrend(int)} 返回列表中的<b>一行</b>，
 * 经 {@code GET /api/public/statistics/order-trend} 提供给管理端「数据大屏」的折线图。
 * <p>
 * <b>统计口径（与实现强绑定）</b>：
 * <ul>
 *   <li>{@code createdOrders}：{@code create_time} 落在该月的订单数，<b>含已取消订单</b>
 *       —— 它衡量的是"这个月下了多少单"，取消与否是后续状态。</li>
 *   <li>{@code completedOrders}：{@code complete_time} 落在该月的订单数。
 *       {@code complete_time} 只在订单完成时写入，因此它天然等价于"该月完成的订单"。</li>
 *   <li><b>两个指标都按"事件发生月"归属，不按订单创建月</b>：一笔 6 月创建、9 月完成的订单，
 *       会同时计入 6 月的 {@code createdOrders} 与 9 月的 {@code completedOrders}。
 *       因此同一个月里 {@code completedOrders > createdOrders} 是<b>正常现象</b>，
 *       不要误判为数据错误。</li>
 * </ul>
 * <p>
 * <b>注意</b>：返回的是<b>连续的自然月</b>（含当月），中间没有数据的月份会补 0，
 * 而不是跳过 —— 折线图需要连续的横轴；调用方不需要自己补齐。
 * <p>
 * <b>注意</b>：月份以<b>应用所在 JVM 的时区</b>换算（{@code YearMonth.from(...)}），
 * 与概览接口里「本月新增」使用 MySQL 的 {@code CURDATE()} 不同源，
 * 应用与数据库时区不一致时，跨月边界可能有一天左右的差异。
 */
/**
 * <b>可序列化约定</b>：本类会被 {@code @Cacheable} 缓存到 Redis（Spring 的 RedisCache 默认用
 * JDK 序列化），因此必须实现 {@link Serializable} 并显式声明 {@code serialVersionUID} ——
 * 不声明时 UID 由编译器按字段签名计算，加一个字段就会让存量缓存全部反序列化失败
 * （本项目已在 2026-09-26 因此类事故导致接口持续 500，见 {@code CacheConfig} 类注释）。
 */
@Data
public class OrderTrendVO implements Serializable {

    /** 显式序列化版本号 —— 加字段时<b>不要</b>改它 */
    private static final long serialVersionUID = 1L;

    /** 月份，格式 {@code yyyy-MM}（如 2026-06） */
    private String month;

    /** 该月创建的订单数（按 create_time，含已取消） */
    private Long createdOrders;

    /** 该月完成的订单数（按 complete_time） */
    private Long completedOrders;
}
