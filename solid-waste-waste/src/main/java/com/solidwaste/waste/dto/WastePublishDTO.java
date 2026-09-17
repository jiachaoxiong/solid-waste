package com.solidwaste.waste.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 固废发布/修改请求DTO
 * <p>
 * 用于产生企业发布新固废信息和修改已有固废信息。
 * 包含固废的基本属性、存放位置坐标和危害等级等信息。
 *
 * @author solid-waste
 */
@Data
public class WastePublishDTO {

    /** 固废分类ID（必填） */
    @NotNull(message = "固废分类不能为空")
    private Long categoryId;

    /** 固废名称，用于市场展示和搜索（必填） */
    @NotBlank(message = "固废名称不能为空")
    private String wasteName;

    /** 固废数量（必填），单位默认为吨 */
    @NotNull(message = "数量不能为空")
    private BigDecimal quantity;

    /** 计量单位，如"吨"、"千克"，默认"吨" */
    private String unit;

    /** 固废产生周期，如"每月50吨"、"一次性" */
    private String generationCycle;

    /** 固废存放地址（必填），用于处置企业评估运输距离 */
    @NotBlank(message = "存放地址不能为空")
    private String storageAddress;

    /** 存放地经度，用于GIS路线计算 */
    private BigDecimal longitude;

    /** 存放地纬度，用于GIS路线计算 */
    private BigDecimal latitude;

    /** 固废主要成分描述，如"建筑渣土"、"废金属" */
    private String composition;

    /** 危害等级：1-一般固废，2-关注固废，3-危险固废 */
    private Integer hazardLevel;

    /** 固废实物图片，JSON数组格式存储多个图片URL */
    private String images;
}
