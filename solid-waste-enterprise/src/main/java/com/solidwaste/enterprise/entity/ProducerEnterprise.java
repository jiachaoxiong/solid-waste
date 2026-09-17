package com.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废产生企业实体 —— 存储固废产生企业的完整信息
 * <p>
 * 产生企业是固废的源头，如工厂、建筑工地、医院等。
 * 可以在平台上发布固废信息，寻找处置企业进行处理。
 * 包含企业基本信息、地理位置（经纬度）、行业类型等核心字段。
 * 继承 BaseEntity 获得 id/createTime/updateTime/isDeleted 等通用字段。
 * <p>
 * 使用 @Data 生成 getter/setter，@EqualsAndHashCode(callSuper = true) 包含父类字段的 equals/hashCode，
 * @TableName 映射到 MySQL 表 t_producer_enterprise。
 *
 * @see com.solidwaste.common.BaseEntity 公共基础实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_producer_enterprise")
public class ProducerEnterprise extends BaseEntity {

    /** 关联用户ID（外键，关联用户表） */
    private Long userId;

    /** 企业名称 */
    private String enterpriseName;

    /** 统一社会信用代码（18位，用于企业身份认证） */
    private String creditCode;

    /** 企业详细地址 */
    private String address;

    /** 省份 */
    private String province;

    /** 城市 */
    private String city;

    /** 区县 */
    private String district;

    /** 企业经度坐标（用于地图展示和空间检索） */
    private BigDecimal longitude;

    /** 企业纬度坐标（用于地图展示和空间检索） */
    private BigDecimal latitude;

    /** 联系人姓名 */
    private String contactPerson;

    /** 联系电话 */
    private String contactPhone;

    /** 行业类型（如 "化工"、"建筑"、"制造"、"医疗" 等） */
    private String industryType;

    /** 营业执照文件URL（上传后返回的OSS地址） */
    private String licenseUrl;

    /** 企业状态（1:正常 0:停用） */
    private Integer status;

    /** 审核状态（0:待审 1:已通过 2:已驳回） */
    private Integer auditStatus;
}
