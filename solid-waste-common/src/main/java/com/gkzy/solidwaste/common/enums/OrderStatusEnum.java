package com.gkzy.solidwaste.common.enums;

import lombok.Getter;

/**
 * 处置订单状态枚举
 * 待确认 → 已确认 → 运输中 → 处置中 → 已完成
 */
@Getter
public enum OrderStatusEnum {

    PENDING(1, "待确认"),
    CONFIRMED(2, "已确认"),
    SHIPPING(3, "运输中"),
    DISPOSING(4, "处置中"),
    COMPLETED(5, "已完成"),
    CANCELLED(6, "已取消");

    private final int code;
    private final String desc;

    OrderStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
