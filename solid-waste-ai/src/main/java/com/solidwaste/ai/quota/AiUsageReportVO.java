package com.solidwaste.ai.quota;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 某个月的企业 AI 用量报表（管理端展示用）
 * <p>
 * 由逐企业明细 {@link #items} 与四列汇总组成。汇总<b>由明细累加得出</b>，
 * 不额外查一次库：两处口径不一致（明细和汇总对不上）比数字本身更伤信任。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiUsageReportVO {

    /** 统计月份，{@code yyyy-MM}（Asia/Shanghai 口径；请求没传月份时就是当前月） */
    private String month;

    /** 有用量记录的企业家数（等于 {@code items.size()}） */
    private Integer enterprises;

    /** 全部企业的输入 token 合计 */
    private Long promptTokens;

    /** 全部企业的输出 token 合计 */
    private Long completionTokens;

    /** 全部企业的输入 + 输出 token 合计 */
    private Long totalTokens;

    /** 全部企业的请求次数合计 */
    private Long requests;

    /**
     * 逐企业明细，按合计 token 倒序（用量最大的排最前）
     * <p>
     * 该月无任何用量时是空列表，<b>不是 null</b>；汇总各项为 0。
     */
    private List<AiUsageMonthlyVO> items;
}
