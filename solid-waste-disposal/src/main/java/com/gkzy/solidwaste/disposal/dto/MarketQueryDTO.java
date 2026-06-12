package com.gkzy.solidwaste.disposal.dto;

import lombok.Data;

/**
 * 固废市场查询DTO —— 处置企业浏览可处置固废时的多维筛选条件
 */
@Data
public class MarketQueryDTO {

    private Integer page = 1;
    private Integer size = 10;

    /** 固废名称关键字 */
    private String keyword;

    /** 固废分类ID */
    private Long categoryId;

    /** 地区(城市名) */
    private String city;

    /** 危害等级 */
    private Integer hazardLevel;

    /** 数量范围-最小值(吨) */
    private Double minQuantity;

    /** 数量范围-最大值(吨) */
    private Double maxQuantity;
}
