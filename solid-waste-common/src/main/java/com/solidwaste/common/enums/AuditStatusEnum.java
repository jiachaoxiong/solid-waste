package com.solidwaste.common.enums;

import lombok.Getter;

import java.util.Arrays;
import java.util.Optional;

/**
 * 审核状态枚举 —— 用于固废信息发布、企业注册等需要审核的业务场景
 * <p>
 * 状态流转：PENDING（待审核） -> APPROVED（审核通过）或 REJECTED（审核驳回）
 * <p>
 * <b>关键约定</b>
 * <ul>
 *   <li>入库的是 {@code code}（0/1/2），前端展示的是 {@code desc}；
 *       两者通过 {@code @Getter} 暴露，修改 {@code code} 等于修改数据字典，需同步迁移历史数据。</li>
 *   <li>本枚举提供 {@link #fromCode} 反查方法，<b>不要用 {@code ordinal()}</b> ——
 *       枚举常量的声明顺序一旦调整，{@code ordinal()} 就会错位。</li>
 *   <li><b>审核状态必须参与业务校验</b>：修复前 {@code auditStatus} 只在管理端审核与列表筛选中使用，
 *       业务链路（发布固废、接单、公开企业详情）<b>完全不看它</b> ——
 *       未审核甚至已驳回的企业可以发布固废、可以接单、可以出现在公开页面上，
 *       入驻审核形同虚设。现由 {@link #isApproved} 提供统一判定。</li>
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

    /**
     * 按状态码反查枚举
     *
     * @param code 状态码，可为 null
     * @return 对应的枚举；code 为 null 或不在 0~2 范围内时返回 {@link Optional#empty()}
     */
    public static Optional<AuditStatusEnum> fromCode(Integer code) {
        if (code == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(status -> status.code == code)
                .findFirst();
    }

    /**
     * 判断某个审核状态码是否为「审核通过」
     * <p>
     * 业务链路判断企业是否具备操作资格时应<b>统一调本方法</b>，
     * 而不是散落地写 {@code auditStatus == 1} 这类字面量。
     * <p>
     * <b>注意</b>：{@code null} 与枚举外的值都返回 {@code false} ——
     * 该列<b>没有数据库默认值</b>（见 {@code ProducerEnterprise#auditStatus} 的注释），
     * 历史数据可能是 NULL。判定为「未通过」是安全的一侧：
     * 宁可让这类企业先去补审核，也不要让它们绕过审核直接经营。
     *
     * @param code 审核状态码，可为 null
     * @return true-审核通过
     */
    public static boolean isApproved(Integer code) {
        return fromCode(code).filter(status -> status == APPROVED).isPresent();
    }
}
