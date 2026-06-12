package com.gkzy.solidwaste.waste.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 固废信息实体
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
