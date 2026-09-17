package com.solidwaste.common.enums;

import lombok.Getter;

/**
 * 审核状态枚举 —— 用于固废信息发布、企业注册等需要审核的业务场景
 * <p>
 * 状态流转：PENDING（待审核） -> APPROVED（审核通过）或 REJECTED（审核驳回）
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

    AuditStatusEnum(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }
}
