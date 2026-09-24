package com.solidwaste.enterprise.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 产生企业信息 DTO —— 产生企业注册/更新时的数据传输对象
 * <p>
 * 用于接收前端提交的产生企业信息，通过 Jakarta Bean Validation 注解
 * 确保必填字段（企业名称、联系人、联系电话）不为空。
 * 与处置企业 DTO 相比，产生企业多了行业类型字段，少了处置能力相关字段。
 * 使用 @Data 注解自动生成 getter/setter/toString/equals/hashCode 方法。
 * <p>
 * <b>关键设计约定</b>：
 * <ul>
 *   <li><b>刻意不包含</b> {@code id}、{@code userId}、{@code auditStatus}、{@code status} 四个字段：
 *       企业ID与用户ID由服务端从 JWT 推导，审核状态由审核接口改写。
 *       若把它们暴露给前端，客户端就能伪造归属（越权写他人资料）或自行"审核通过"。</li>
 *   <li>{@code @Valid} 校验只覆盖企业名称、联系人、联系电话三项；其余字段一律允许为空，
 *       因此"保存成功"不等于"资料完整"，管理员审核时仍需人工核验。</li>
 *   <li>更新走 {@code BeanUtil.copyProperties(dto, entity)}：<b>null 字段同样会被拷过去</b>，
 *       即前端漏传某个可选字段会把已在库中的值覆盖成 null（当前实现未做忽略空值的处理）。</li>
 * </ul>
 * <p>
 * 注意：本类只做承载与校验，不含任何业务逻辑；真正的落库与审核重置在
 * {@link com.solidwaste.enterprise.service.impl.ProducerEnterpriseServiceImpl#updateEnterprise} 中。
 */
@Data
public class ProducerEnterpriseDTO {

    /** 企业名称（必填） */
    @NotBlank(message = "企业名称不能为空")
    private String enterpriseName;

    /** 统一社会信用代码（可选，18位） */
    /** 补充说明：不传会把库中已有值覆盖为 null，表单回填时需一并提交 */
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
    /** 补充说明：使用 BigDecimal 而非 double，避免经纬度精度丢失 */
    private BigDecimal longitude;

    /** 企业纬度坐标（用于地图定位） */
    /** 补充说明：使用 BigDecimal 而非 double，避免经纬度精度丢失 */
    private BigDecimal latitude;

    /** 联系人姓名（必填） */
    @NotBlank(message = "联系人不能为空")
    private String contactPerson;

    /** 联系电话（必填） */
    @NotBlank(message = "联系电话不能为空")
    private String contactPhone;

    /** 行业类型（如 "化工"、"建筑"、"制造" 等） */
    /** 补充说明：产生企业特有字段，处置企业 DTO 无此字段 */
    private String industryType;

    /** 营业执照文件URL（上传后返回的地址） */
    /** 补充说明：通常由文件上传接口先返回 URL，再随本表单一起提交 */
    private String licenseUrl;

    /**
     * 企业简介
     * <p>
     * V3 迁移补上了库列 —— 此前「企业信息」页的「企业简介」填了会被静默丢弃
     * （DTO 与 {@code t_producer_enterprise} 都没有这个字段）。
     */
    private String description;
}
