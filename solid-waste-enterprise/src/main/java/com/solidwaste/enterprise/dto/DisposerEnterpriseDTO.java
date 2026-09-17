package com.solidwaste.enterprise.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 处置企业信息 DTO —— 处置企业注册/更新时的数据传输对象
 * <p>
 * 用于接收前端提交的处置企业信息，通过 Jakarta Bean Validation 注解
 * 确保必填字段（企业名称、联系人、联系电话、年处置能力）不为空。
 * 使用 @Data 注解自动生成 getter/setter/toString/equals/hashCode 方法。
 */
@Data
public class DisposerEnterpriseDTO {

    /** 企业名称（必填） */
    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;

    /** 统一社会信用代码（可选，18位） */
    private String creditCode;

    /** 企业详细地址 */
    private String address;

    /** 省份 */
    private String province;

    /** 城市 */
    private String city;

    /** 区县 */
    private String district;

    /** 企业经度坐标（用于地图定位） */
    private BigDecimal longitude;

    /** 企业纬度坐标（用于地图定位） */
    private BigDecimal latitude;

    /** 联系人姓名（必填） */
    @NotBlank(message = "联系人不能为空")
    private String contactPerson;

    /** 联系电话（必填） */
    @NotBlank(message = "联系电话不能为空")
    private String contactPhone;

    /** 年处置能力（吨，必填） */
    @NotNull(message = "年处置能力不能为空")
    private BigDecimal disposalCapacity;

    /** 可处置固废类型（逗号分隔的分类ID，如 "1,2,5"） */
    private String disposalTypes;

    /** 处置许可证文件URL（上传后返回的地址） */
    private String licenseUrl;
}
