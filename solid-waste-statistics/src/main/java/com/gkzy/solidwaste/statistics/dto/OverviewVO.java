package com.gkzy.solidwaste.statistics.dto;

import lombok.Data;

/**
 * 平台数据概览VO
 */
@Data
public class OverviewVO {

    /** 产生企业总数 */
    private Long totalProducers;

    /** 处置企业总数 */
    private Long totalDisposers;

    /** 累计发布固废数 */
    private Long totalWastePublished;

    /** 累计处置量(吨) */
    private Double totalDisposalQuantity;

    /** 资源化利用率(%) */
    private Double recyclingRate;

    /** 本月新增固废数 */
    private Long newWasteThisMonth;

    /** 本月完成订单数 */
    private Long completedOrdersThisMonth;
}
