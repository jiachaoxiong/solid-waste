package com.gkzy.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.gkzy.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废产生企业实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_producer_enterprise")
public class ProducerEnterprise extends BaseEntity {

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

    /** 行业类型 */
    private String industryType;

    /** 营业执照URL */
    private String licenseUrl;

    /** 状态 */
    private Integer status;

    /** 审核状态：0待审,1通过,2驳回 */
    private Integer auditStatus;
}
