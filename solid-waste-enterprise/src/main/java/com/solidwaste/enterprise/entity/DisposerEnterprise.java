package com.solidwaste.enterprise.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.solidwaste.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 固废处置企业实体 —— 存储固废处置企业的完整信息
 * <p>
 * 处置企业具备固废处理能力，可接收产生企业发布的固废信息。
 * 包含企业基本信息、地理位置（经纬度）、年处置能力、可处置废物类型、
 * 资质许可证等核心字段。继承 BaseEntity 获得 id/createTime/updateTime/isDeleted 等通用字段。
 * <p>
 * 使用 @Data 生成 getter/setter，@EqualsAndHashCode(callSuper = true) 包含父类字段的 equals/hashCode，
 * @TableName 映射到 MySQL 表 t_disposer_enterprise。
 *
 * @see com.solidwaste.common.BaseEntity 公共基础实体
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("t_disposer_enterprise")
public class DisposerEnterprise extends BaseEntity {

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

    /** 年处置能力（单位：吨） */
    private BigDecimal disposalCapacity;

    /** 可处置固废类型（JSON 数组格式，存储分类ID列表） */
    private String disposalTypes;

    /** 处置许可证文件URL（上传后返回的OSS地址） */
    private String licenseUrl;

    /** 企业状态（1:正常 0:停用） */
    private Integer status;

    /** 审核状态（0:待审 1:已通过 2:已驳回） */
    private Integer auditStatus;
}
