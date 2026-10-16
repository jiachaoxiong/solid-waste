package com.solidwaste.ai.quota;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.solidwaste.ai.entity.AiUsageMonthly;
import com.solidwaste.ai.mapper.AiUsageMonthlyMapper;
import com.solidwaste.common.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * AI 用量查询服务 —— 把 {@code t_ai_usage_monthly} 的计量数据整理成管理端报表
 * <p>
 * <b>只读</b>：本类不写任何计量数据（写入由 {@code AiQuotaPort#recordUsage} 在对话链路上完成），
 * 也不调整额度 —— 额度目前只能改配置重启。
 * <p>
 * <b>为什么需要它</b>：配额启用之后，用量变成了一个"看不见的开关" ——
 * 企业被拦下来时，管理员既不知道是谁用掉的，也无法判断限额该调高还是调低。
 * 本类补的就是这个可观测性缺口。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>月份必填校验而不是"错了就按当前月"</b>：调用方把 {@code 2026-1}（少写一位）或
 *       {@code 2026-13} 传进来时，如果静默回退到当前月，得到的是一份<b>看起来正常</b>的错误报表 ——
 *       这种错误比直接报错难查得多。因此格式非法一律抛 {@code BusinessException(400)}。</li>
 *   <li><b>月份不传 = 当前月</b>：管理端首次打开页面不想自己算月份，这是唯一允许的省略情形。</li>
 *   <li><b>企业名缺失不编造</b>：企业被删除后用量行还在（这正是保留计量的意义），
 *       此时名字显示为占位文案，而不是拿 ID 冒充名字。</li>
 *   <li><b>脏数据跳过而不是整页失败</b>：身份字段为 null 的行（理论上被 NOT NULL 约束挡住）
 *       会被跳过并记 warn —— 一条坏数据不该让管理员看不到整个月的账单。</li>
 *   <li><b>空月份不查企业表</b>：没有任何用量行时直接返回空报表，省掉一次无意义的批量查询。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiQuotaUsageService {

    /** 统计月份口径 —— 与计量一侧保持一致，不用数据库时区 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 月份格式：四位年 + 两位月，月份限定 01-12
     * <p>
     * 刻意不用 {@code YearMonth.parse} 捕获异常来判断：那样连 {@code 2026-1} 这种
     * "看起来像但不是约定格式"的写法也会被接受，而前端的月份选择器永远给两位月份，
     * 多一种可接受的写法只会让接口契约变模糊。
     */
    private static final Pattern MONTH_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    /** 企业反查不到时的占位文案（企业已删除 / ID 与类型不匹配） */
    static final String UNKNOWN_ENTERPRISE_NAME = "（企业已删除）";

    private final AiUsageMonthlyMapper usageMapper;
    private final AiEnterpriseDirectoryPort directoryPort;

    /**
     * 生成某个月的企业用量报表
     *
     * @param month 统计月份，{@code yyyy-MM}；为 null / 空白时取当前月（Asia/Shanghai）
     * @return 报表（逐企业明细按合计 token 倒序 + 汇总）
     * @throws BusinessException 月份格式非法（code=400）
     */
    public AiUsageReportVO monthlyReport(String month) {
        String statMonth = normalizeMonth(month);

        List<AiUsageMonthly> rows = usageMapper.selectList(Wrappers.<AiUsageMonthly>lambdaQuery()
                .eq(AiUsageMonthly::getStatMonth, statMonth)
                // 库层先给出稳定顺序，便于同一份数据每次返回的原始顺序一致（最终排序按用量在内存里做）
                .orderByAsc(AiUsageMonthly::getEnterpriseType)
                .orderByAsc(AiUsageMonthly::getEnterpriseId));

        List<AiUsageMonthly> validRows = new ArrayList<>(rows.size());
        for (AiUsageMonthly row : rows) {
            if (row.getEnterpriseType() == null || row.getEnterpriseId() == null) {
                log.warn("AI 用量行缺少企业身份，已跳过展示: id={}, statMonth={}", row.getId(), statMonth);
                continue;
            }
            validRows.add(row);
        }

        Map<AiEnterpriseRef, String> names = resolveNames(validRows);

        List<AiUsageMonthlyVO> items = new ArrayList<>(validRows.size());
        long promptTotal = 0L;
        long completionTotal = 0L;
        long requestsTotal = 0L;
        for (AiUsageMonthly row : validRows) {
            AiEnterpriseRef ref = new AiEnterpriseRef(row.getEnterpriseType(), row.getEnterpriseId());
            long prompt = nullToZero(row.getPromptTokens());
            long completion = nullToZero(row.getCompletionTokens());
            long requests = nullToZero(row.getRequests());
            items.add(AiUsageMonthlyVO.builder()
                    .enterpriseType(ref.type())
                    .enterpriseId(ref.id())
                    .enterpriseName(names.getOrDefault(ref, UNKNOWN_ENTERPRISE_NAME))
                    .statMonth(row.getStatMonth())
                    .promptTokens(prompt)
                    .completionTokens(completion)
                    .totalTokens(prompt + completion)
                    .requests(requests)
                    .build());
            promptTotal += prompt;
            completionTotal += completion;
            requestsTotal += requests;
        }

        // 用量大的排前面：管理员打开页面第一眼要看到的是"谁在花钱"
        items.sort(Comparator.comparingLong(AiUsageMonthlyVO::getTotalTokens).reversed()
                .thenComparing(AiUsageMonthlyVO::getEnterpriseType)
                .thenComparing(AiUsageMonthlyVO::getEnterpriseId));

        return AiUsageReportVO.builder()
                .month(statMonth)
                .enterprises(items.size())
                .promptTokens(promptTotal)
                .completionTokens(completionTotal)
                .totalTokens(promptTotal + completionTotal)
                .requests(requestsTotal)
                .items(items)
                .build();
    }

    /**
     * 批量反查企业名
     * <p>
     * 结果 Map 只包含查到的企业；查不到的交给调用方回退成占位文案。
     */
    private Map<AiEnterpriseRef, String> resolveNames(List<AiUsageMonthly> rows) {
        if (rows.isEmpty()) {
            // 该月没有任何用量：不必为了一份空报表去查企业表
            return Map.of();
        }
        List<AiEnterpriseRef> refs = new ArrayList<>(rows.size());
        for (AiUsageMonthly row : rows) {
            refs.add(new AiEnterpriseRef(row.getEnterpriseType(), row.getEnterpriseId()));
        }
        Map<AiEnterpriseRef, String> names = directoryPort.displayNames(refs);
        return names == null ? Map.of() : names;
    }

    /**
     * 月份归一化：空白取当前月，格式非法直接报错
     *
     * @param month 原始入参（可能为 null）
     * @return 形如 {@code yyyy-MM} 的月份
     * @throws BusinessException 格式非法（code=400）
     */
    String normalizeMonth(String month) {
        if (!StringUtils.hasText(month)) {
            return YearMonth.now(ZONE).toString();
        }
        String trimmed = month.trim();
        if (!MONTH_PATTERN.matcher(trimmed).matches()) {
            throw new BusinessException(400,
                    "月份格式必须是 yyyy-MM（例如 " + YearMonth.now(ZONE) + "），当前值：" + trimmed);
        }
        return trimmed;
    }

    /**
     * 库中的用量列理论上非 null；历史数据可能为 null，统一按 0 处理
     * <p>
     * 参数类型用 {@code Number} 而不是 {@code Long}：本表两列 token 是 {@code Long}、
     * 请求数是 {@code Integer}，写成 {@code Long} 会让后者无法编译通过。
     */
    private static long nullToZero(Number value) {
        return value == null ? 0L : value.longValue();
    }
}
