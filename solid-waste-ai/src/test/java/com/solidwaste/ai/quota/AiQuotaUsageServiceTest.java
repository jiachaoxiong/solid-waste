package com.solidwaste.ai.quota;

import com.solidwaste.ai.entity.AiUsageMonthly;
import com.solidwaste.ai.mapper.AiUsageMonthlyMapper;
import com.solidwaste.common.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link AiQuotaUsageService} 单元测试 —— 管理端 AI 用量报表
 * <p>
 * <b>为什么这些用例值得存在</b>：配额一旦生效就是"看不见的开关"，
 * 报表是管理员唯一的观测窗口。这里重点守住四类容易静默出错的点：
 * <ol>
 *   <li><b>月份口径</b>：错月份不能静默回退成当前月（否则返回一份"看起来正常"的错报表）；</li>
 *   <li><b>汇总口径</b>：明细与汇总必须同源（对不上比数字错更伤信任）；</li>
 *   <li><b>缺席不编造</b>：企业反查不到时用占位文案，不能拿 ID 冒充名字；</li>
 *   <li><b>脏数据不炸整页</b>：身份为 null、token 为 null 的行只跳过/按 0，不让管理员看不到整月账单。</li>
 * </ol>
 * <p>
 * 用 Mockito 直接注入 Mapper 与目录端口，不起 Spring 容器：本类逻辑全在内存里，
 * 唯一的外部依赖就是那两条 SQL 的返回值。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiQuotaUsageService 企业 AI 用量报表")
class AiQuotaUsageServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Mock
    private AiUsageMonthlyMapper usageMapper;

    @Mock
    private AiEnterpriseDirectoryPort directoryPort;

    @InjectMocks
    private AiQuotaUsageService service;

    // ==================== 测试数据构造 ====================

    /** 造一行计量数据；token/请求数传 null 用于验证"空值按 0" */
    private static AiUsageMonthly row(String type, Long enterpriseId, String month,
                                      Long prompt, Long completion, Integer requests) {
        AiUsageMonthly entity = new AiUsageMonthly();
        entity.setEnterpriseType(type);
        entity.setEnterpriseId(enterpriseId);
        entity.setStatMonth(month);
        entity.setPromptTokens(prompt);
        entity.setCompletionTokens(completion);
        entity.setRequests(requests);
        return entity;
    }

    /** 把若干"身份 → 名字"配成目录端口的返回值 */
    private static Map<AiEnterpriseRef, String> names(Object... typeIdNameTriples) {
        Map<AiEnterpriseRef, String> map = new java.util.HashMap<>();
        for (int i = 0; i < typeIdNameTriples.length; i += 3) {
            map.put(new AiEnterpriseRef((String) typeIdNameTriples[i], (Long) typeIdNameTriples[i + 1]),
                    (String) typeIdNameTriples[i + 2]);
        }
        return map;
    }

    /** 取出报表里某家企业的明细，找不到直接失败（避免下标错位掩盖问题） */
    private static AiUsageMonthlyVO itemOf(AiUsageReportVO report, String type, Long id) {
        return report.getItems().stream()
                .filter(it -> type.equals(it.getEnterpriseType()) && id.equals(it.getEnterpriseId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("报表里没有 " + type + "/" + id + " 的明细"));
    }

    // ==================== 月份口径 ====================

    @Nested
    @DisplayName("月份归一化")
    class 月份归一化 {

        @Test
        @DisplayName("不传月份时使用当前月（Asia/Shanghai），且不查企业表")
        void 不传月份时使用当前月() {
            when(usageMapper.selectList(any())).thenReturn(List.of());

            AiUsageReportVO report = service.monthlyReport(null);

            assertThat(report.getMonth()).isEqualTo(YearMonth.now(ZONE).toString());
            assertThat(report.getItems()).isEmpty();
            assertThat(report.getEnterprises()).isZero();
            // 该月没有用量：不该为一份空报表去查企业表
            verifyNoInteractions(directoryPort);
        }

        @Test
        @DisplayName("空白月份（空串 / 全空格）等同于不传，取当前月")
        void 空白月份取当前月() {
            when(usageMapper.selectList(any())).thenReturn(List.of());

            assertThat(service.monthlyReport("").getMonth()).isEqualTo(YearMonth.now(ZONE).toString());
            assertThat(service.monthlyReport("   ").getMonth()).isEqualTo(YearMonth.now(ZONE).toString());
        }

        @Test
        @DisplayName("合法月份原样返回，并去掉首尾空格")
        void 合法月份原样返回() {
            when(usageMapper.selectList(any())).thenReturn(List.of());

            assertThat(service.monthlyReport("2026-07").getMonth()).isEqualTo("2026-07");
            // 前端 occasional 空格不该被当成非法值：先 trim 再校验
            assertThat(service.monthlyReport("  2026-07  ").getMonth()).isEqualTo("2026-07");
            // 边界月份必须合法（正则写错最容易把 01 或 12 排除掉）
            assertThat(service.monthlyReport("2026-01").getMonth()).isEqualTo("2026-01");
            assertThat(service.monthlyReport("2026-12").getMonth()).isEqualTo("2026-12");
        }

        @Test
        @DisplayName("非法月份抛 400 业务异常，且不查库、不静默回退到当前月")
        void 非法月份被拒绝() {
            List<String> invalid = List.of("2026-1", "2026-13", "2026-00", "26-07", "2026/07", "abc", "2026-07-01");

            for (String bad : invalid) {
                BusinessException ex = catchThrowableOfType(() -> service.monthlyReport(bad), BusinessException.class);
                assertThat(ex).as("月份 %s 应被拒绝", bad).isNotNull();
                assertThat(ex.getCode()).as("月份 %s 的业务码", bad).isEqualTo(400);
                assertThat(ex.getMessage()).as("月份 %s 的提示应说明格式", bad).contains("yyyy-MM");
            }
            // 关键：非法入参一个字节都不该打到数据库上
            verifyNoInteractions(usageMapper, directoryPort);
        }
    }

    // ==================== 明细与汇总 ====================

    @Nested
    @DisplayName("明细与汇总")
    class 明细与汇总 {

        @Test
        @DisplayName("按合计 token 倒序排列，汇总由明细累加得出")
        void 明细倒序且汇总同源() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 100L, 50L, 2),
                    row(AiEnterpriseRef.TYPE_DISPOSER, 9L, "2026-07", 10L, 5L, 1),
                    row(AiEnterpriseRef.TYPE_PRODUCER, 2L, "2026-07", 300L, 200L, 3)));
            when(directoryPort.displayNames(any())).thenReturn(names(
                    AiEnterpriseRef.TYPE_PRODUCER, 1L, "甲产生企业",
                    AiEnterpriseRef.TYPE_DISPOSER, 9L, "乙处置企业",
                    AiEnterpriseRef.TYPE_PRODUCER, 2L, "丙产生企业"));

            AiUsageReportVO report = service.monthlyReport("2026-07");

            // 排序：用量大的排前面（500 → 150 → 15），管理员第一眼看到"谁在花钱"
            assertThat(report.getItems()).extracting(AiUsageMonthlyVO::getEnterpriseId)
                    .containsExactly(2L, 1L, 9L);
            assertThat(report.getEnterprises()).isEqualTo(3);
            // 汇总 = 明细累加：410 输入 / 255 输出 / 665 合计 / 6 次请求
            assertThat(report.getPromptTokens()).isEqualTo(410L);
            assertThat(report.getCompletionTokens()).isEqualTo(255L);
            assertThat(report.getTotalTokens()).isEqualTo(665L);
            assertThat(report.getRequests()).isEqualTo(6L);
            assertThat(report.getMonth()).isEqualTo("2026-07");

            AiUsageMonthlyVO first = itemOf(report, AiEnterpriseRef.TYPE_PRODUCER, 2L);
            assertThat(first.getEnterpriseName()).isEqualTo("丙产生企业");
            assertThat(first.getTotalTokens()).isEqualTo(500L);
            assertThat(first.getRequests()).isEqualTo(3L);
        }

        @Test
        @DisplayName("同一 ID 不同类型的行业企业不会串号（企业名与用量各自独立）")
        void 两张企业表同号不串数据() {
            // 产生企业 1 与处置企业 1 是两家完全不同的企业；它们必须各自成行、各自取名
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 100L, 0L, 1),
                    row(AiEnterpriseRef.TYPE_DISPOSER, 1L, "2026-07", 7L, 0L, 1)));
            when(directoryPort.displayNames(any())).thenReturn(names(
                    AiEnterpriseRef.TYPE_PRODUCER, 1L, "产生一号",
                    AiEnterpriseRef.TYPE_DISPOSER, 1L, "处置一号"));

            AiUsageReportVO report = service.monthlyReport("2026-07");

            assertThat(report.getItems()).hasSize(2);
            assertThat(itemOf(report, AiEnterpriseRef.TYPE_PRODUCER, 1L).getEnterpriseName()).isEqualTo("产生一号");
            assertThat(itemOf(report, AiEnterpriseRef.TYPE_DISPOSER, 1L).getEnterpriseName()).isEqualTo("处置一号");
        }

        @Test
        @DisplayName("企业反查不到时显示占位文案，不拿 ID 冒充名字")
        void 企业查不到时用占位文案() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 100L, 0L, 1),
                    row(AiEnterpriseRef.TYPE_DISPOSER, 9L, "2026-07", 10L, 0L, 1)));
            // 处置企业已被删除：目录端口只返回产生企业
            when(directoryPort.displayNames(any())).thenReturn(names(AiEnterpriseRef.TYPE_PRODUCER, 1L, "甲产生企业"));

            AiUsageReportVO report = service.monthlyReport("2026-07");

            assertThat(itemOf(report, AiEnterpriseRef.TYPE_PRODUCER, 1L).getEnterpriseName()).isEqualTo("甲产生企业");
            assertThat(itemOf(report, AiEnterpriseRef.TYPE_DISPOSER, 9L).getEnterpriseName())
                    .isEqualTo(AiQuotaUsageService.UNKNOWN_ENTERPRISE_NAME);
            // 用量行仍然保留：企业被删不代表这个月没花过钱
            assertThat(report.getTotalTokens()).isEqualTo(110L);
        }

        @Test
        @DisplayName("目录端口返回空 Map / null 时都不炸，统一走占位文案")
        void 目录端口返回空或null都安全() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 5L, 0L, 1)));
            when(directoryPort.displayNames(any())).thenReturn(Map.of());

            assertThat(itemOf(service.monthlyReport("2026-07"), AiEnterpriseRef.TYPE_PRODUCER, 1L)
                    .getEnterpriseName()).isEqualTo(AiQuotaUsageService.UNKNOWN_ENTERPRISE_NAME);

            // 端口契约说"不返回 null"，但真返回 null 时也不能让报表 500
            when(directoryPort.displayNames(any())).thenReturn(null);
            assertThat(itemOf(service.monthlyReport("2026-07"), AiEnterpriseRef.TYPE_PRODUCER, 1L)
                    .getEnterpriseName()).isEqualTo(AiQuotaUsageService.UNKNOWN_ENTERPRISE_NAME);
        }

        @Test
        @DisplayName("该月无任何用量：返回空明细与全 0 汇总，不是空指针也不是 404")
        void 无用量时返回空报表() {
            when(usageMapper.selectList(any())).thenReturn(new ArrayList<>());

            AiUsageReportVO report = service.monthlyReport("2026-07");

            assertThat(report.getItems()).isNotNull().isEmpty();
            assertThat(report.getEnterprises()).isZero();
            assertThat(report.getTotalTokens()).isZero();
            assertThat(report.getRequests()).isZero();
            verifyNoInteractions(directoryPort);
        }
    }

    // ==================== 脏数据 ====================

    @Nested
    @DisplayName("脏数据容错")
    class 脏数据容错 {

        @Test
        @DisplayName("身份缺失的行被跳过，不影响其它企业的数据")
        void 身份缺失的行被跳过() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(null, 1L, "2026-07", 100L, 0L, 1),
                    row(AiEnterpriseRef.TYPE_PRODUCER, null, "2026-07", 100L, 0L, 1),
                    row(AiEnterpriseRef.TYPE_PRODUCER, 2L, "2026-07", 30L, 20L, 1)));
            when(directoryPort.displayNames(any())).thenReturn(names(AiEnterpriseRef.TYPE_PRODUCER, 2L, "正常企业"));

            AiUsageReportVO report = service.monthlyReport("2026-07");

            // 一条坏数据不该让管理员看不到整个月的账单
            assertThat(report.getItems()).hasSize(1);
            assertThat(report.getEnterprises()).isEqualTo(1);
            assertThat(report.getTotalTokens()).isEqualTo(50L);
            assertThat(report.getRequests()).isEqualTo(1L);
        }

        @Test
        @DisplayName("token / 请求数列为 null 时按 0 处理，不抛 NPE")
        void 空值按零处理() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", null, null, null)));
            when(directoryPort.displayNames(any())).thenReturn(names(AiEnterpriseRef.TYPE_PRODUCER, 1L, "甲企业"));

            AiUsageReportVO report = service.monthlyReport("2026-07");

            AiUsageMonthlyVO item = report.getItems().get(0);
            assertThat(item.getPromptTokens()).isZero();
            assertThat(item.getCompletionTokens()).isZero();
            assertThat(item.getTotalTokens()).isZero();
            assertThat(item.getRequests()).isZero();
            assertThat(report.getTotalTokens()).isZero();
        }

        @Test
        @DisplayName("查库只进行一次，且不逐行查企业（批量反查）")
        void 只查一次库并批量反查企业() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 1L, 1L, 1),
                    row(AiEnterpriseRef.TYPE_PRODUCER, 2L, "2026-07", 1L, 1L, 1),
                    row(AiEnterpriseRef.TYPE_PRODUCER, 3L, "2026-07", 1L, 1L, 1)));
            when(directoryPort.displayNames(any())).thenReturn(Map.of());

            service.monthlyReport("2026-07");

            verify(usageMapper).selectList(any());
            // 三家企业的名字必须一次问完：逐行查库会让报表随企业数线性变慢
            verify(directoryPort).displayNames(any());
        }
    }

    // ==================== 月份传参 ====================

    @Nested
    @DisplayName("查询条件")
    class 查询条件 {

        @Test
        @DisplayName("反查企业名时用的正是报表里那些身份")
        void 反查身份与明细一致() {
            when(usageMapper.selectList(any())).thenReturn(List.of(
                    row(AiEnterpriseRef.TYPE_PRODUCER, 1L, "2026-07", 1L, 1L, 1),
                    row(AiEnterpriseRef.TYPE_DISPOSER, 9L, "2026-07", 1L, 1L, 1)));
            when(directoryPort.displayNames(any())).thenAnswer(invocation -> {
                @SuppressWarnings("unchecked")
                List<AiEnterpriseRef> refs = new ArrayList<>((java.util.Collection<AiEnterpriseRef>) invocation.getArgument(0));
                // 端口收到的是"明细里的身份"，不是随便编的
                assertThat(refs).containsExactlyInAnyOrder(
                        new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 1L),
                        new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, 9L));
                return refs.stream().collect(Collectors.toMap(r -> r, Object::toString));
            });

            AiUsageReportVO report = service.monthlyReport("2026-07");

            assertThat(report.getItems()).hasSize(2);
        }
    }
}
