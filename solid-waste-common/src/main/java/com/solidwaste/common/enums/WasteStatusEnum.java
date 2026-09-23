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
 * <p>
 * <b>关键约定与易踩坑处</b>
 * <ul>
 *   <li>{@code code} 的取值<b>不连续也不按枚举顺序</b>：PUBLISHED=1、PROCESSING=2、
 *       COMPLETED=3、OFFLINE=0（下架被放在声明的最后，但码值是 0）。
 *       代码中未见关于该编码的历史说明，<b>具体含义以数据库字典/产品约定为准</b>；
 *       无论如何都<b>绝不能用 {@code ordinal()} 当作状态码</b>。</li>
 *   <li>{@code PROCESSING} 在业务上表示"已被处置企业接单占用"，是防止重复接单的关键状态：
 *       处置企业提交方案时通过条件更新（{@code WHERE status = 1}）抢占，抢不到即失败。</li>
 *   <li>本枚举未提供 {@code code → 枚举} 的反查方法，需要反查时遍历 {@link #values()} 比对
 *       {@code getCode()}。</li>
 *   <li>枚举不可变、线程安全，可任意共享；{@code desc} 仅供展示，不可用于逻辑判断。</li>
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

    /**
     * 枚举构造器 —— 由 JVM 在类加载时按常量声明顺序调用，业务代码无法手动触发。
     *
     * @param code 状态码，入库值，取值 1-待处置 / 2-处置中 / 3-已处置 / 0-已下架
     * @param desc 状态描述，面向用户展示的中文文案
     */
    WasteStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
