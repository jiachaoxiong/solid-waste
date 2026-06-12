package com.gkzy.solidwaste.statistics.dto;

import lombok.Data;
import java.math.BigDecimal;

/**
 * 区域统计VO
 */
@Data
public class RegionStatsVO {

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
