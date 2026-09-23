package com.solidwaste.common.enums;

import lombok.Getter;

/**
 * 审核状态枚举 —— 用于固废信息发布、企业注册等需要审核的业务场景
 * <p>
 * 状态流转：PENDING（待审核） -> APPROVED（审核通过）或 REJECTED（审核驳回）
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>入库的是 {@code code}（0/1/2），前端展示的是 {@code desc}；
 *       两者通过 {@code @Getter} 暴露，修改 {@code code} 等于修改数据字典，需同步迁移历史数据。</li>
 *   <li>本枚举<b>未提供</b> {@code code → 枚举} 的反查方法，需要反查时请自行遍历
 *       {@link #values()} 比对 {@code getCode()}，不要用 {@code ordinal()} ——
 *       枚举常量的声明顺序一旦调整，{@code ordinal()} 就会错位。</li>
 *   <li>枚举天然线程安全且不可变，可作为常量随意共享。</li>
 * </ul>
 *
 * @author solid-waste
 */
@Getter
public enum AuditStatusEnum {

    /** 待审核 —— 提交后等待管理员审核 */
    PENDING(0, "待审核"),

    /** 审核通过 —— 管理员审核通过，数据可对外展示 */
    APPROVED(1, "审核通过"),

    /** 审核驳回 —— 管理员审核驳回，需要重新修改后提交 */
    REJECTED(2, "审核驳回");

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
     * @param code 状态码，入库值，取值 0-待审核 / 1-审核通过 / 2-审核驳回
     * @param desc 状态描述，面向用户展示的中文文案
     */
    AuditStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
