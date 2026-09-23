package com.solidwaste.disposal.dto;

import com.solidwaste.disposal.entity.DisposalOrder;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 处置订单VO —— 包含关联信息
 * <p>
 * 在订单实体之上补充前端展示所需的关联字段（固废名称、双方企业名称、状态中文描述）。
 * <p>
 * <b>职责</b>：作为订单查询接口的统一出参。订单表里只有各种ID（固废ID、企业ID、状态码），
 * 前端无法直接展示，因此用本 VO 承载「查出来的名字」。
 * <p>
 * <b>关键设计 / 约定</b>：
 * <ul>
 *   <li>通过继承 {@link DisposalOrder} 复用全部订单字段，因此 {@code BeanUtil.copyProperties(order, vo)}
 *       可以一次性把实体属性拷贝过来，新增实体字段时无需改动 VO。</li>
 *   <li>4 个扩展字段全部由 {@code DisposalServiceImpl#convertToVO} 填充：
 *       固废名称、产废企业名称、处置企业名称以及状态中文描述。</li>
 *   <li>{@code statusDesc} 由 {@link com.solidwaste.common.enums.OrderStatusEnum} 反查得到，
 *       若数据库中出现枚举未定义的状态码，该字段会保持 null（不会报错）。</li>
 * </ul>
 * <p>
 * <b>注意</b>：{@code @EqualsAndHashCode(callSuper = true)} 让比较包含父类字段，
 * 但 Lombok 生成的 equals 依赖可变字段，本类只适合做数据传输对象，不要作为 Map 的 key 长期持有。
 * 另外继承实体意味着 VO 里也带有 {@code deleted} 等审计字段，对外暴露时按需裁剪。
 *
 * @author solid-waste
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DisposalOrderVO extends DisposalOrder {

    /** 固废名称 */
    private String wasteName;

    /** 产生企业名称 */
    private String producerName;

    /** 处置企业名称 */
    private String disposerName;

    /** 订单状态描述 */
    private String statusDesc;
}
