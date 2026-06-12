package com.gkzy.solidwaste.waste.dto;

import lombok.Data;

/**
 * 固废查询DTO — 支持多维筛选
 */
@Data
public class WasteQueryDTO {

    /** 当前页码 */
    private Integer page = 1;

    /** 每页大小 */
    private Integer size = 10;

    /** 固废名称(模糊搜索) */
    private String wasteName;

    /** 前端关键词搜索(映射到wasteName) */
    private String keyword;

    /** 分类ID */
    private Long categoryId;

    /** 产生企业ID */
    private Long producerId;

    /** 状态 */
    private Integer status;

    /** 危害等级：1一般,2关注,3危险 */
    private Integer hazardLevel;

    /** 所在城市 */
    private String city;

    /** 地区关键字(兼容旧参数) */
    private String region;
}
