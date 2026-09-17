package com.solidwaste.common.enums;

import lombok.Getter;

/**
 * 固废状态枚举 —— 管理固废信息从发布到下架的完整生命周期
 * <p>
 * 状态流转：
 * <ul>
 *   <li>PUBLISHED（待处置）→ PROCESSING（处置中）：处置企业确认订单后</li>
 *   <li>PROCESSING（处置中）→ COMPLETED（已处置）：处置完成后</li>
 *   <li>任意状态 → OFFLINE（已下架）：产生企业主动下架</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum WasteStatusEnum {

    /** 待处置 —— 固废信息已发布，等待处置企业接单 */
    PUBLISHED(1, "待处置"),

    /** 处置中 —— 已有处置企业在处理该固废 */
    PROCESSING(2, "处置中"),

    /** 已处置 —— 固废处置完成 */
    COMPLETED(3, "已处置"),

    /** 已下架 —— 产生企业主动下架，不再对外展示 */
    OFFLINE(0, "已下架");

    /**
     * 状态码 —— 存储在数据库中的数值
     */
    private final int code;

    /**
     * 状态描述 —— 用于前端展示的中文文本
     */
    private final String desc;

    WasteStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
