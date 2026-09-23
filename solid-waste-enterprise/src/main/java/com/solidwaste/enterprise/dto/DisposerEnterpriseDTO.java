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
 * <p>
 * <b>关键设计约定</b>：
 * <ul>
 *   <li><b>刻意不包含</b> {@code id}、{@code userId}、{@code auditStatus}、{@code status}：
 *       企业归属与审核结论只能由服务端决定，不接受客户端传参（防越权与防自审）。</li>
 *   <li>比产生企业 DTO 多一个必填的 {@link #disposalCapacity}（年处置能力），
 *       少一个 industryType —— 处置企业的行业固定为"固废处置"，由公开接口写死返回。</li>
 *   <li>更新走 {@code BeanUtil.copyProperties(dto, entity)} 且不过滤 null，
 *       前端只提交"要改的字段"会把其余字段清空，需整表单提交。</li>
 * </ul>
 */
@Data
public class DisposerEnterpriseDTO {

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

    /** 年处置能力（吨，必填） */
    @NotNull(message = "年处置能力不能为空")
    private BigDecimal disposalCapacity;

    /** 可处置固废类型（逗号分隔的分类ID，如 "1,2,5"） */
    /**
     * 补充说明 —— 该字段的格式约定不一致之处：
     * <p>
     * 注意：这里是<b>逗号分隔字符串</b>，而实体 {@code DisposerEnterprise#disposalTypes} 的注释写的是
     * "JSON 数组格式" —— 两处描述不一致，实际存什么取决于前端传参，数据库侧不做解析，
     * 因此本字段目前既不能用于精确查询，也无法保证格式统一。
     */
    private String disposalTypes;

    /** 处置许可证文件URL（上传后返回的地址） */
    /** 补充说明：管理员审核处置资质的关键依据 */
    private String licenseUrl;
}
