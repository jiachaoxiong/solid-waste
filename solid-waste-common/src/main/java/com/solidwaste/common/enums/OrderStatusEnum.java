package com.solidwaste.common.enums;

import lombok.Getter;

/**
 * 处置订单状态枚举 —— 跟踪固废处置订单从产生到完成的全生命周期
 * <p>
 * 正常流转路径：PENDING 待确认 → CONFIRMED 已确认 → SHIPPING 运输中 → DISPOSING 处置中 → COMPLETED 已完成
 * <p>
 * 异常流转：任意非终态节点可转到 CANCELLED 已取消
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>{@code code} 直接决定订单表的 {@code status} 列取值，注意它从 <b>1</b> 开始而非 0，
 *       不要与数组下标混用。</li>
 *   <li>本枚举<b>不校验流转合法性</b>：例如"待确认"能否直接跳到"已完成"，需要在 Service 层
 *       自行判断（{@code DisposalServiceImpl} 中就存在"仅待确认可取消"这类显式校验）。</li>
 *   <li>本枚举未提供 {@code code → 枚举} 的反查方法，需要展示状态描述时请遍历
 *       {@link #values()} 比对 {@code getCode()}（见 {@code DisposalServiceImpl#convertToVO}），
 *       不要依赖 {@code ordinal()}。</li>
 *   <li>{@code desc} 是给用户看的中文文案，前端不应基于文案做逻辑判断，逻辑必须基于 {@code code}。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum OrderStatusEnum {

    /** 待确认 —— 处置企业已提交处置方案（即"接单"），等待产废企业确认 */
    PENDING(1, "待确认"),

    /** 已确认 —— 产废企业已确认该处置方案，订单正式成立 */
    CONFIRMED(2, "已确认"),

    /** 运输中 —— 固废正在从产生企业运往处置企业 */
    SHIPPING(3, "运输中"),

    /** 处置中 —— 固废已到达处置企业，正在进行处置作业 */
    DISPOSING(4, "处置中"),

    /** 已完成 —— 固废处置完成，订单终结 */
    COMPLETED(5, "已完成"),

    /** 已取消 —— 订单被取消（可由任意一方发起） */
    CANCELLED(6, "已取消");

    /**
     * 状态码 —— 存储在数据库中的数值
     */
    private final int code;

    /**
     * 状态描述 —— 用于前端展示的中文文本
     */
    private final String desc;

    /**
     * 枚举构造器 —— 由 JVM 在类加载时按常量声明顺序调用，业务代码无法手动触发。
     *
     * @param code 状态码，入库值，取值 1~6，与常量声明顺序无关
     * @param desc 状态描述，面向用户展示的中文文案
     */
    OrderStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
