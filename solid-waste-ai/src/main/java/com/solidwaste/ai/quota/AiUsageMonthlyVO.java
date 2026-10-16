package com.solidwaste.ai.quota;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单个企业某月的 AI 用量明细（管理端展示用）
 * <p>
 * <b>金额/数量字段一律是包装类型 {@code Long} 而不是 {@code long}</b>：
 * 库里两列都是 {@code NOT NULL DEFAULT 0}，但历史数据或手工导入仍可能是 NULL，
 * 用包装类型可以在组装时显式判空（{@code AiQuotaUsageService} 里统一按 0 处理），
 * 而不是让一个空值在别处炸成 NPE。
 * <p>
 * {@code totalTokens} 是 {@code promptTokens + completionTokens} 的<b>加工值</b>，
 * 库里并不存这一列 —— 把它放在这里是为了让前端排序/展示不必自己做加法（也避免两处口径不一致）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiUsageMonthlyVO {

    /** 企业类型：{@code PRODUCER} / {@code DISPOSER}（两张企业表 id 空间独立，类型必须一起展示） */
    private String enterpriseType;

    /** 企业ID（对应类型表的主键，不是用户ID） */
    private Long enterpriseId;

    /**
     * 企业名
     * <p>
     * 反查不到时由服务层写成占位文案（如"（企业已删除）"），不会为 null。
     */
    private String enterpriseName;

    /** 统计月份，{@code yyyy-MM} */
    private String statMonth;

    /** 输入 token 合计 */
    private Long promptTokens;

    /** 输出 token 合计 */
    private Long completionTokens;

    /** 输入 + 输出 token 合计（加工值，非库中列） */
    private Long totalTokens;

    /**
     * 请求次数
     * <p>
     * <b>包含"没有拿到 usage"的调用</b>（那种情况 token 记 0 但次数仍 +1），
     * 因此"requests 有值而 tokens 为 0"不是数据错误，而是真实存在的异常调用。
     */
    private Long requests;
}
