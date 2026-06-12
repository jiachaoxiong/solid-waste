package com.gkzy.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废处置企业实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposer_enterprise")
public class DisposerEnterprise extends BaseEntity {

    /** 关联用户ID */
    private Long userId;

    /** 企业名称 */
    private String enterpriseName;

    /** 统一社会信用代码 */
    private String creditCode;

    /** 企业地址 */
    private String address;

    /** 省 */
    private String province;

    /** 市 */
    private String city;

    /** 区县 */
    private String district;

    /** 经度 */
    private BigDecimal longitude;

    /** 纬度 */
    private BigDecimal latitude;

    /** 联系人 */
    private String contactPerson;

    /** 联系电话 */
    private String contactPhone;

    /** 年处置能力(吨) */
    private BigDecimal disposalCapacity;

    /** 可处置固废类型(JSON) */
    private String disposalTypes;

    /** 处置许可证URL */
    private String licenseUrl;

    /** 状态 */
    private Integer status;

    /** 审核状态 */
    private Integer auditStatus;
}
