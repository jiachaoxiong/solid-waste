package com.solidwaste.common.enums;

import lombok.Getter;

/**
 * 处置订单状态枚举 —— 跟踪固废处置订单从产生到完成的全生命周期
 * <p>
 * 正常流转路径：PENDING 待确认 → CONFIRMED 已确认 → SHIPPING 运输中 → DISPOSING 处置中 → COMPLETED 已完成
 * <p>
 * 异常流转：任意非终态节点可转到 CANCELLED 已取消
 *
 * @author solid-waste
 */
@Getter
public enum OrderStatusEnum {

    /** 待确认 —— 产生企业已提交订单，等待处置企业确认 */
    PENDING(1, "待确认"),

    /** 已确认 —— 处置企业已确认接收订单 */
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

    OrderStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
