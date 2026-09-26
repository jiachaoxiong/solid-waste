package com.solidwaste.disposal.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 处置订单实体 —— 固废处置业务核心数据
 * <p>
 * 对应表 {@code t_disposal_order}。
 * <p>
 * <b>职责</b>：记录一次「处置企业接单」的完整契约：由谁产废、由谁处置、处置方式与方案内容、
 * 报价与约定处置量、运输路线与成本、当前流转状态，以及完成后的评价信息。
 * 一条订单 = 一个固废信息 + 一个处置方案。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li><b>状态流转</b>：{@code status} 取值见 {@link com.solidwaste.common.enums.OrderStatusEnum}，
 *       正常链路为 1待确认 → 2已确认 → 3运输中 → 4处置中 → 5已完成，异常分支为 6已取消。
 *       状态由 Service 层写入，实体本身不做流转校验。</li>
 *   <li><b>两侧存企业ID</b>：{@code producerId} / {@code disposerId} 都是<b>企业ID</b>（对应
 *       {@code t_producer_enterprise.id} / {@code t_disposer_enterprise.id}），
 *       <b>不是</b> JWT 里的用户ID。Service 层比较权限时必须先做 userId → 企业ID 的转换。</li>
 *   <li>{@code orderNo} 是业务侧唯一编号（SW + 时间戳 + 随机数），由
 *       {@link com.solidwaste.common.util.OrderNoGenerator} 生成，用于对外展示与排查，不参与主键。</li>
 *   <li>继承 {@link com.solidwaste.common.BaseEntity}，因此天然带有 id、createTime、updateTime、
 *       createdBy、updatedBy、deleted 六个公共字段；审计字段由
 *       {@link com.solidwaste.common.handler.AuditMetaObjectHandler} 自动填充。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code completeTime} / {@code rating} / {@code remark} 只在订单完成时才有值，
 * 未完成前为 null；{@code transportRoute} / {@code estimatedDistance} / {@code estimatedCost}
 * 目前在处置模块的代码路径中并未写入，读取时需按可空处理。
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposal_order")
public class DisposalOrder extends BaseEntity {

    /** 序列化版本号 —— 必须显式声明，理由见 {@link com.solidwaste.common.BaseEntity} 的注释 */
    private static final long serialVersionUID = 1L;

    /** 订单编号（SW + 时间戳 + 随机数） */
    private String orderNo;

    /** 固废信息ID */
    private Long wasteId;

    /** 产生企业ID */
    private Long producerId;

    /** 处置企业ID */
    private Long disposerId;

    /** 处置方案内容 */
    private String planContent;

    /** 处置方式（回收/填埋/焚烧/资源化） */
    private String disposalMethod;

    /** 再生产品描述 */
    private String targetProduct;

    /** 报价(元) */
    private BigDecimal quotedPrice;

    /** 约定处置量(吨) */
    private BigDecimal agreedQuantity;

    /** 运输路线(JSON) */
    private String transportRoute;

    /** 预计距离(公里) —— 系统按起终点坐标估算的直线距离（与 declaredDistance 区分：那个是申报值） */
    private BigDecimal estimatedDistance;

    /** 预估运输成本(元) */
    private BigDecimal estimatedCost;

    /**
     * 预计处置周期(天) —— 处置企业在方案里承诺的工期
     * <p>
     * 由 V3 迁移补上的列：在此之前「提交处置方案」页填了会被静默丢弃。
     * 注意与 {@link #completeTime} 的区别：本字段是**事前承诺**，后者是**事后事实**。
     */
    private Integer estimatedDays;

    /**
     * 申报运输里程(公里) —— 处置企业在提交方案时填写的运输距离
     * <p>
     * 由 V4 迁移补上的列。<b>与 {@link #estimatedDistance} 是两列，不要混用</b>：
     * <ul>
     *   <li>{@code estimatedDistance} 是 {@code RouteServiceImpl} 按起终点经纬度算出的
     *       <b>系统估算</b>（Haversine 直线距离，会写回本表）；</li>
     *   <li>本字段是处置企业<b>申报</b>的值。之所以需要它：系统没有可靠的坐标来源 ——
     *       按城市兜底时同城两端会落成同一个点，算出来的距离恒为 0；
     *       而处置企业本来就清楚这条路线，由它申报比系统瞎猜更可信。</li>
     * </ul>
     * 因此两者来源、可信度都不同，页面上必须分开标注（申报值 / 系统估算），不可互相冒充。
     */
    private BigDecimal declaredDistance;

    /**
     * 方案备注 —— 处置企业提交方案时填写的说明
     * <p>
     * 由 V3 迁移补上的列。<b>与 {@link #remark}（评价备注）是两列</b>：
     * 后者由产生企业在完成订单并评价时写入，会整列覆盖，
     * 若把方案备注也放进那一列，评价一发生方案备注就没了。
     */
    private String planRemark;

    /** 状态：1待确认,2已确认,3运输中,4处置中,5已完成,6已取消 */
    private Integer status;

    /** 完成时间 */
    private LocalDateTime completeTime;

    /** 评价(1-5星) */
    private Integer rating;

    /** 评价备注 */
    private String remark;
}
