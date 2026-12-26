package com.solidwaste.statistics.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 区域统计VO
 * <p>
 * <b>职责</b>：描述京津冀某一省级行政区（北京 / 天津 / 河北）的固废产生与处置概况，
 * 是 {@code StatisticsServiceImpl#getRegionStats()} 返回列表中的<b>一行</b>，
 * 经 {@code GET /api/public/statistics/region} 提供，前端按 {@code regionName} 渲染三地对比卡片或图表。
 * <p>
 * <b>统计口径（与实现强绑定）</b>：
 * <ul>
 *   <li>{@code regionName}：取值固定为「北京」「天津」「河北」，
 *       与 {@code t_producer_enterprise.province} / {@code t_disposer_enterprise.province}
 *       做<b>字符串精确匹配</b>。库里若存的是「北京市」「河北省」等全称，该行所有指标都会是 0
 *       —— 这是本模块最常见的「查不到数据」原因。</li>
 *   <li>{@code producerCount} / {@code disposerCount}：按 province 等值筛选后的企业计数，
 *       不区分企业状态。</li>
 *   <li>{@code wasteCount} / {@code totalQuantity}：该省<b>所有产生企业</b>名下的固废
 *       （不限状态，含已下架）在内存中过滤后的条数与重量合计，单位为<b>吨</b>。</li>
 *   <li>{@code disposedQuantity}：归属该省产生企业的、状态为「已完成(5)」的订单，
 *       其 {@code agreedQuantity} 求和，单位为<b>吨</b>。这里按<b>产废方</b>归属，
 *       不是按处置企业所在地归属。</li>
 *   <li>{@code disposalRate}：{@code disposedQuantity / totalQuantity × 100}。
 *       <b>这是跨表口径</b>：分子来自处置订单的约定量、分母来自固废表的申报量，
 *       两者并不严格对应，因此该值<b>可能大于 100</b>（重复接单、分批处置、单位不统一等），
 *       前端不要做 min(100) 截断。</li>
 * </ul>
 * <p>
 * <b>注意</b>：实现<b>始终返回固定 3 条</b>记录且顺序固定（北京 → 天津 → 河北），
 * 即使某地区完全没有数据也会返回一条全 0 的记录，不做空区域剔除。
 * <p>
 * <b>注意</b>：{@code totalQuantity} / {@code disposedQuantity} 是 {@link java.math.BigDecimal}，
 * 但由 {@code BigDecimal.valueOf(double)} 构造，精度已受 double 转换影响；
 * 序列化后是 JSON 数字而非字符串，大数值在前端可能被转为浮点。
 */
/**
 * <b>可序列化约定</b>：本类会被 {@code @Cacheable} 缓存到 Redis（Spring 的 RedisCache 默认用
 * JDK 序列化），因此必须实现 {@link Serializable} 并显式声明 {@code serialVersionUID} ——
 * 不声明时 UID 由编译器按字段签名计算，加一个字段就会让存量缓存全部反序列化失败
 * （本项目已在 2026-09-26 因此类事故导致接口持续 500，见 {@code CacheConfig} 类注释）。
 */
@Data
public class RegionStatsVO implements Serializable {

    /** 显式序列化版本号 —— 加字段时<b>不要</b>改它 */
    private static final long serialVersionUID = 1L;

    /** 地区名称（北京/天津/河北） */
    private String regionName;

    /** 产生企业数 */
    private Long producerCount;

    /** 处置企业数 */
    private Long disposerCount;

    /** 固废发布数 */
    private Long wasteCount;

    /** 总产生量(吨) */
    private BigDecimal totalQuantity;

    /** 已处置量(吨) */
    private BigDecimal disposedQuantity;

    /** 处置率(%) */
    private Double disposalRate;
}
