package com.solidwaste.waste.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;

/**
 * 固废发布/修改请求DTO
 * <p>
 * 用于产生企业发布新固废信息和修改已有固废信息。
 * 包含固废的基本属性、存放位置坐标和危害等级等信息。
 *
 * <p><b>关键设计约定</b>
 * <ul>
 *   <li><b>发布与修改复用同一个 DTO</b>：发布走
 *       {@code WasteServiceImpl#publish}（补 producerId、status=1、publishTime 后插入），
 *       修改走 {@code WasteServiceImpl#update}（属性拷贝到已存在实体，并<b>忽略</b>
 *       id、producerId、createTime、status、publishTime）。因此本类中<b>不含</b>这些字段，
 *       客户端也无法通过本 DTO 篡改固废归属或状态。</li>
 *   <li><b>校验由 {@code @Valid} 在 Controller 层触发</b>：仅 categoryId、wasteName、quantity、
 *       storageAddress 四个字段加了下述 Jakarta Validation 注解，其余字段完全不校验；
 *       修改接口同样@Valid，因此修改时这四个字段也必须整体回传，否则会被判为不合法。</li>
 *   <li><b>hazardLevel 取值约定</b>：1-一般固废、2-关注固废、3-危险固废。
 *       目前<b>没有</b>加 {@code @Min/@Max} 等范围校验，传入 0 或 99 也会被原样落库。</li>
 *   <li><b>unit 缺省语义</b>：注释约定默认「吨」，但本类<b>未设置</b>字段默认值，
 *       不传即为 null，前端如需默认展示请自行兜底或由库表默认值处理。</li>
 * </ul>
 *
 * <p><b>易踩坑处</b>
 * <ul>
 *   <li>{@code images} 是 JSON 数组格式的字符串（形如 {@code ["url1","url2"]}），
 *       不是文件上传字段；非法 JSON 不会在参数绑定阶段报错，只会在前端渲染时出问题。</li>
 *   <li>{@code longitude} / {@code latitude} 非必填，允许为 null；
 *       依赖坐标做路线规划的功能必须先判空。</li>
 *   <li>本类没有任何字段能影响固废状态：下架只能走专门的删除/下架接口，
 *       想靠修改接口把状态改回「待处置」是行不通的（status 被显式忽略）。</li>
 *   <li>DTO 与实体字段同名靠 {@code BeanUtil.copyProperties} 反射拷贝，
 *       新增字段时务必保证两侧命名一致，否则会静默拷贝不上（既不报错也无日志）。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Data
public class WastePublishDTO {

    /** 固废分类ID（必填） */
    @NotNull(message = "固废分类不能为空")
    private Long categoryId;

    /** 固废名称，用于市场展示和搜索（必填） */
    @NotBlank(message = "固废名称不能为空")
    private String wasteName;

    /** 固废数量（必填），单位默认为吨 */
    @NotNull(message = "数量不能为空")
    private BigDecimal quantity;

    /** 计量单位，如"吨"、"千克"，默认"吨" */
    private String unit;

    /** 固废产生周期，如"每月50吨"、"一次性" */
    private String generationCycle;

    /** 固废存放地址（必填），用于处置企业评估运输距离 */
    @NotBlank(message = "存放地址不能为空")
    private String storageAddress;

    /** 存放地经度，用于GIS路线计算 */
    private BigDecimal longitude;

    /** 存放地纬度，用于GIS路线计算 */
    private BigDecimal latitude;

    /** 固废主要成分描述，如"建筑渣土"、"废金属" */
    private String composition;

    /**
     * 备注说明 —— 其他需要说明的信息
     * <p>
     * 与 {@code composition}（主要成分）是两个字段：前者描述"由什么组成"，
     * 本字段承载"还有什么要说"。V3 迁移补上了对应的库列，此前填了不落库。
     */
    private String description;

    /** 危害等级：1-一般固废，2-关注固废，3-危险固废 */
    private Integer hazardLevel;

    /** 固废实物图片，JSON数组格式存储多个图片URL */
    private String images;
}
