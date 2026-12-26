package com.solidwaste.statistics.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 城市统计VO —— 按城市汇总的固废发布量
 * <p>
 * <b>职责</b>：描述「某一个城市发布了多少条固废」，
 * 是 {@code StatisticsServiceImpl#getCityStats()} 返回列表中的<b>一行</b>，
 * 经 {@code GET /api/public/statistics/city} 提供给管理端「数据大屏」的柱状图。
 * <p>
 * <b>统计口径（与实现强绑定，改动前先读实现）</b>：
 * <ul>
 *   <li>{@code wasteCount}：固废表<b>全表计数</b>，含已下架(0)等所有状态 ——
 *       与 {@link OverviewVO#getTotalWastePublished()} 口径一致，
 *       因此本接口所有行的 {@code wasteCount} 之和<b>等于</b>概览里的「固废发布总量」。
 *       前端如果把这两处放在一起展示，数字必须能对上。</li>
 *   <li>{@code cityName}：取自<b>产生企业</b>的 {@code city} 列。固废表自身<b>没有</b>城市字段
 *       （存放位置只有自由文本的 {@code storage_address}），所以"固废属于哪个城市"只能
 *       通过「产生企业 → 其城市」间接归属。这意味着：产生企业改名/迁址后，历史固废会跟着换城市。</li>
 *   <li>{@code cityName} 可能为「未知」：当固废的 {@code producer_id} 在产生企业表中查不到
 *       （历史脏数据），或该企业的 {@code city} 为空时，统一归入「未知」而不是丢弃 ——
 *       否则各城市之和会小于总数，看起来像统计漏数。</li>
 * </ul>
 * <p>
 * <b>注意</b>：列表按 {@code wasteCount} <b>降序</b>排列；数量相同时按城市名排序，
 * 保证同一份数据每次返回的顺序完全一致（否则前端图表会莫名跳动）。
 * <p>
 * <b>注意</b>：只返回<b>有固废的城市</b>（不会像 {@link RegionStatsVO} 那样补齐空地区），
 * 因为城市数量不固定、补齐会污染图表坐标轴；前端需自行处理"城市很少"的情况。
 */
/**
 * <b>可序列化约定</b>：本类会被 {@code @Cacheable} 缓存到 Redis（Spring 的 RedisCache 默认用
 * JDK 序列化），因此必须实现 {@link Serializable} 并显式声明 {@code serialVersionUID} ——
 * 不声明时 UID 由编译器按字段签名计算，加一个字段就会让存量缓存全部反序列化失败
 * （本项目已在 2026-09-26 因此类事故导致接口持续 500，见 {@code CacheConfig} 类注释）。
 */
@Data
public class CityStatsVO implements Serializable {

    /** 显式序列化版本号 —— 加字段时<b>不要</b>改它 */
    private static final long serialVersionUID = 1L;

    /** 城市名（取自产生企业的 city）；无法归属时为「未知」 */
    private String cityName;

    /** 该城市名下的固废条数（含已下架） */
    private Long wasteCount;
}
