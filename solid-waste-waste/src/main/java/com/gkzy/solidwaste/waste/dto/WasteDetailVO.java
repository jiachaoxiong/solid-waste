package com.gkzy.solidwaste.waste.dto;

import com.gkzy.solidwaste.waste.entity.WasteInfo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 固废详情VO —— 包含企业和分类信息
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WasteDetailVO extends WasteInfo {

    /** 产生企业名称（与 enterpriseName 同义，前端兼容） */
    private String producerName;

    /** 产生企业名称（前端字段名） */
    private String enterpriseName;

    /** 产生企业ID（前端字段名） */
    private Long enterpriseId;

    /** 企业信用代码 */
    private String creditCode;

    /** 企业地址 */
    private String enterpriseAddress;

    /** 企业联系电话 */
    private String contactPhone;

    /** 分类名称 */
    private String categoryName;

    /** 企业所在城市 */
    private String enterpriseCity;
}
