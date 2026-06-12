package com.gkzy.solidwaste.common.enums;

import lombok.Getter;

/**
 * 固废状态枚举
 */
@Getter
public enum WasteStatusEnum {

    PUBLISHED(1, "待处置"),
    PROCESSING(2, "处置中"),
    COMPLETED(3, "已处置"),
    OFFLINE(0, "已下架");

    private final int code;
    private final String desc;

    WasteStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
