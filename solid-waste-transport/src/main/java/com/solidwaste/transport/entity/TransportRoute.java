package com.solidwaste.transport.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 运输路线实体
 * <p>
 * <b>职责</b>：映射 MySQL 表 {@code t_transport_route}，持久化一次运输路线计算的结果快照
 * （起终点坐标/地址、距离、预估耗时以及完整结果的 JSON 明细）。
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>继承 {@link com.solidwaste.common.BaseEntity}，自带主键、创建/更新时间、审计人
 *       （{@code createdBy} / {@code updatedBy}）以及逻辑删除标识 {@code deleted}；
 *       这些列由 MyBatis-Plus 的自动填充处理器统一维护，业务代码不要手动赋值。</li>
 *   <li><b>写入时机</b>：仅在 Redis 缓存未命中、真正执行了一次路线计算时插入一条记录；
 *       命中缓存的请求不会重复落库。因此本表记录的是「计算流水」而非「查询流水」，
 *       行数天然小于接口调用次数。</li>
 *   <li>距离与耗时使用 {@code BigDecimal} 而非 double，便于后续在 SQL 中聚合时避免浮点误差；
 *       写入前已在服务层四舍五入保留 2 位小数。</li>
 *   <li>{@code routeDetail} 冗余存放完整结果对象的 JSON 文本，用于问题溯源，
 *       查询列表时无需解析它。</li>
 * </ul>
 * <p>
 * <b>注意</b>：数据库层面 {@code origin_lng/origin_lat/dest_lng/dest_lat} 与两个地址列都是
 * {@code NOT NULL}，坐标列为 {@code DECIMAL(10,7)}（约厘米级精度，够用且不会有浮点误差）；
 * 因此实体字段一旦为 null 就会在插入时报错 —— 这反过来也保证了本表不会存下「缺坐标」的脏记录。
 * 另外表上建有 {@code idx_od(origin_lng, origin_lat, dest_lng, dest_lat)} 复合索引，
 * 为后续「相同起终点直接复用历史路线」一类的查询预留。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_transport_route")
public class TransportRoute extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 起点地址 */
    private String originAddr;

    /** 起点经度 */
    private BigDecimal originLng;

    /** 起点纬度 */
    private BigDecimal originLat;

    /** 终点地址 */
    private String destAddr;

    /** 终点经度 */
    private BigDecimal destLng;

    /** 终点纬度 */
    private BigDecimal destLat;

    /** 距离(公里) */
    private BigDecimal distanceKm;

    /** 预估耗时(小时) */
    private BigDecimal estimatedHours;

    /** 路线详情(JSON) */
    private String routeDetail;
}
