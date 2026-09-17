package com.solidwaste.waste.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 固废信息实体
 * <p>
 * 固废管理模块的核心数据实体，记录产生企业发布的每一条固废信息。
 * 包含固废的基本属性（名称、分类、数量）、存放位置坐标、危害等级和生命周期状态。
 * 对应数据库表 t_waste_info。
 *
 * <p>状态流转说明：
 * <ul>
 *   <li>1-待处置：发布后的初始状态，公开市场可见</li>
 *   <li>2-处置中：已有处置企业提交方案并确认</li>
 *   <li>3-已处置：处置完成</li>
 *   <li>0-已下架：产生企业主动下架</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_waste_info")
public class WasteInfo extends BaseEntity {

    /** 产生企业ID */
    private Long producerId;

    /** 固废分类ID */
    private Long categoryId;

    /** 固废名称 */
    private String wasteName;

    /** 固废编码 */
    private String wasteCode;

    /** 数量(吨) */
    private BigDecimal quantity;

    /** 计量单位 */
    private String unit;

    /** 产生周期 */
    private String generationCycle;

    /** 存放地址 */
    private String storageAddress;

    /** 存放地经度 */
    private BigDecimal longitude;

    /** 存放地纬度 */
    private BigDecimal latitude;

    /** 主要成分 */
    private String composition;

    /** 危害等级：1一般,2关注,3危险 */
    private Integer hazardLevel;

    /** 实物图片(JSON) */
    private String images;

    /** 状态：1待处置,2处置中,3已处置,0已下架 */
    private Integer status;

    /** 发布时间 */
    private LocalDateTime publishTime;
}
