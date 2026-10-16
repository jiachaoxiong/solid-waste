package com.solidwaste.quota;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.solidwaste.ai.entity.AiUsageMonthly;
import com.solidwaste.ai.mapper.AiUsageMonthlyMapper;
import com.solidwaste.ai.quota.AiEnterpriseRef;
import com.solidwaste.common.BusinessException;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code AiQuotaServiceImpl} 单元测试 —— 企业归属解析与配额拦截
 * <p>
 * <b>为什么必须测这个类</b>：它是"AI 花了谁的钱、还能不能花"的唯一判定点。
 * 一旦企业归属解析错（例如把 userId 当 enterpriseId、或忽略企业类型），
 * 后果不是报错而是<b>静默错误计费</b>：账单归错了企业、或者产生企业与处置企业共用一个额度池。
 * 这类缺陷不会抛异常，只能在单元测试里钉死。
 * <p>
 * <b>身份是怎么构造的</b>：{@code resolve} 通过 {@code CurrentUserUtil.getRoleOrNull()}
 * 从 Spring Security 上下文取角色，因此这里直接往 {@code SecurityContextHolder} 里放一个
 * 带 {@code ROLE_xxx} 权限的 Authentication —— <b>不 mock 静态工具类</b>，
 * 走的是与生产完全相同的读取路径（避免"测试里通过了、线上取不到角色"）。
 * <p>
 * <b>完全离线</b>：三个 Mapper 全部打桩，不连数据库、不产生任何费用。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiQuotaServiceImpl 企业配额")
class AiQuotaServiceImplTest {

    private static final long USER_ID = 5L;
    private static final long ENTERPRISE_ID = 9L;
    private static final long MONTHLY_LIMIT = 1000L;

    @Mock
    private ProducerEnterpriseMapper producerEnterpriseMapper;

    @Mock
    private DisposerEnterpriseMapper disposerEnterpriseMapper;

    @Mock
    private AiUsageMonthlyMapper usageMapper;

    private AiQuotaServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AiQuotaServiceImpl(producerEnterpriseMapper, disposerEnterpriseMapper, usageMapper);
        ReflectionTestUtils.setField(service, "quotaEnabled", true);
        ReflectionTestUtils.setField(service, "monthlyTokens", MONTHLY_LIMIT);
    }

    @AfterEach
    void tearDown() {
        // SecurityContextHolder 是 ThreadLocal：不清理会污染同一线程里的后续用例
        SecurityContextHolder.clearContext();
    }

    /**
     * 以指定角色登录（principal 与权限的写法和 JwtAuthenticationFilter 保持一致）
     */
    private void loginAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                String.valueOf(USER_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private ProducerEnterprise producerEnterprise() {
        ProducerEnterprise enterprise = new ProducerEnterprise();
        enterprise.setId(ENTERPRISE_ID);
        enterprise.setUserId(USER_ID);
        return enterprise;
    }

    private DisposerEnterprise disposerEnterprise() {
        DisposerEnterprise enterprise = new DisposerEnterprise();
        enterprise.setId(ENTERPRISE_ID);
        enterprise.setUserId(USER_ID);
        return enterprise;
    }

    /** 构造一条"本月已用 prompt + completion"的计量行 */
    private AiUsageMonthly usageRow(long prompt, long completion) {
        AiUsageMonthly usage = new AiUsageMonthly();
        usage.setPromptTokens(prompt);
        usage.setCompletionTokens(completion);
        return usage;
    }

    @Nested
    @DisplayName("企业归属解析 resolve()")
    class Resolve {

        @Test
        @DisplayName("产生企业账号 → PRODUCER + 企业ID")
        void shouldResolveProducerEnterprise() {
            loginAs("PRODUCER");
            when(producerEnterpriseMapper.selectList(any(Wrapper.class)))
                    .thenReturn(List.of(producerEnterprise()));

            AiEnterpriseRef ref = service.resolve(USER_ID);

            assertThat(ref).isNotNull();
            assertThat(ref.type()).isEqualTo(AiEnterpriseRef.TYPE_PRODUCER);
            // 关键断言：用的是【企业ID】而不是传入的【用户ID】——
            // 两者都是 Long，传错不会报错，只会静默记到不存在的企业头上
            assertThat(ref.id()).isEqualTo(ENTERPRISE_ID);
        }

        @Test
        @DisplayName("处置企业账号 → DISPOSER + 企业ID（查的是处置企业表）")
        void shouldResolveDisposerEnterprise() {
            loginAs("DISPOSER");
            when(disposerEnterpriseMapper.selectList(any(Wrapper.class)))
                    .thenReturn(List.of(disposerEnterprise()));

            AiEnterpriseRef ref = service.resolve(USER_ID);

            assertThat(ref).isNotNull();
            assertThat(ref.type()).isEqualTo(AiEnterpriseRef.TYPE_DISPOSER);
            assertThat(ref.id()).isEqualTo(ENTERPRISE_ID);
            // 两张企业表 id 空间独立 ⇒ 处置企业账号绝不能去查产生企业表
            verify(producerEnterpriseMapper, never()).selectList(any(Wrapper.class));
        }

        @Test
        @DisplayName("管理员不计入任何企业配额")
        void shouldNotMeterAdmin() {
            loginAs("ADMIN");

            assertThat(service.resolve(USER_ID)).isNull();
        }

        @Test
        @DisplayName("匿名与非法身份（null / 0 / 负数）不计量")
        void shouldNotMeterAnonymous() {
            assertThat(service.resolve(null)).isNull();
            assertThat(service.resolve(0L)).isNull();
            assertThat(service.resolve(-1L)).isNull();
        }

        @Test
        @DisplayName("账号尚未完善企业资料 → 不计量，而不是报错")
        void shouldReturnNullWhenEnterpriseMissing() {
            loginAs("PRODUCER");
            when(producerEnterpriseMapper.selectList(any(Wrapper.class))).thenReturn(List.of());

            assertThat(service.resolve(USER_ID)).isNull();
        }

        @Test
        @DisplayName("脏数据：一个账号关联多家企业 → 取第一条且不抛异常")
        void shouldTolerateMultipleEnterprises() {
            loginAs("PRODUCER");
            ProducerEnterprise second = producerEnterprise();
            second.setId(999L);
            when(producerEnterpriseMapper.selectList(any(Wrapper.class)))
                    .thenReturn(List.of(producerEnterprise(), second));

            AiEnterpriseRef ref = service.resolve(USER_ID);

            // 换成 selectOne 这里会抛 TooManyResultsException，把一次普通问答变成 500
            assertThat(ref).isNotNull();
            assertThat(ref.id()).isEqualTo(ENTERPRISE_ID);
        }

        @Test
        @DisplayName("quota.enabled=false 时完全不计量（等价于关闭本功能）")
        void shouldSkipWhenDisabled() {
            ReflectionTestUtils.setField(service, "quotaEnabled", false);
            loginAs("PRODUCER");

            assertThat(service.resolve(USER_ID)).isNull();
            verify(producerEnterpriseMapper, never()).selectList(any(Wrapper.class));
        }
    }

    @Nested
    @DisplayName("配额前置检查 assertWithinQuota()")
    class AssertQuota {

        private final AiEnterpriseRef ref = new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, ENTERPRISE_ID);

        @Test
        @DisplayName("已用达到限额 → 抛 429，且消息里带上已用量与限额")
        void shouldRejectWhenLimitReached() {
            when(usageMapper.selectOne(any(Wrapper.class))).thenReturn(usageRow(600, 400));

            assertThatThrownBy(() -> service.assertWithinQuota(ref))
                    .isInstanceOf(BusinessException.class)
                    .hasMessageContaining("1000")
                    .hasMessageContaining("已达上限");
        }

        @Test
        @DisplayName("未达限额 → 放行")
        void shouldAllowBelowLimit() {
            when(usageMapper.selectOne(any(Wrapper.class))).thenReturn(usageRow(100, 50));

            assertThatCode(() -> service.assertWithinQuota(ref)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("本月还没有任何用量 → 放行（不查不到就报错）")
        void shouldAllowWhenNoUsageRow() {
            when(usageMapper.selectOne(any(Wrapper.class))).thenReturn(null);

            assertThatCode(() -> service.assertWithinQuota(ref)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("企业身份为 null（匿名/管理员）→ 不查库、直接放行")
        void shouldSkipForNullEnterprise() {
            assertThatCode(() -> service.assertWithinQuota(null)).doesNotThrowAnyException();

            verify(usageMapper, never()).selectOne(any(Wrapper.class));
        }

        @Test
        @DisplayName("monthly-tokens ≤ 0 表示只计量不拦截")
        void shouldAllowWhenUnlimited() {
            ReflectionTestUtils.setField(service, "monthlyTokens", 0L);

            assertThatCode(() -> service.assertWithinQuota(ref)).doesNotThrowAnyException();
            // 关键：不限量时连用量都不必查（省一次查询）
            verify(usageMapper, never()).selectOne(any(Wrapper.class));
        }
    }

    @Nested
    @DisplayName("事后计量 recordUsage()")
    class RecordUsage {

        private final AiEnterpriseRef ref = new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, ENTERPRISE_ID);

        @Test
        @DisplayName("按 (类型, 企业ID, 当月) 原子累加，月份是 yyyy-MM")
        void shouldAccumulateWithMonthKey() {
            service.recordUsage(ref, 120, 45);

            ArgumentCaptor<String> monthCaptor = ArgumentCaptor.forClass(String.class);
            verify(usageMapper).accumulate(eq(AiEnterpriseRef.TYPE_DISPOSER), eq(ENTERPRISE_ID),
                    monthCaptor.capture(), eq(120L), eq(45L));
            assertThat(monthCaptor.getValue()).matches("\\d{4}-\\d{2}");
        }

        @Test
        @DisplayName("token 为负数按 0 记账，不写负值")
        void shouldClampNegativeTokens() {
            service.recordUsage(ref, -1, -100);

            verify(usageMapper).accumulate(anyString(), anyLong(), anyString(), eq(0L), eq(0L));
        }

        @Test
        @DisplayName("企业身份为 null → 不写库")
        void shouldSkipForNullEnterprise() {
            service.recordUsage(null, 100, 100);

            verify(usageMapper, never()).accumulate(anyString(), anyLong(), anyString(), anyLong(), anyLong());
        }

        @Test
        @DisplayName("计量写入失败被吞掉：用户不能因为统计失败而拿不到已经付费的回答")
        void shouldSwallowWriteFailure() {
            when(usageMapper.accumulate(anyString(), anyLong(), anyString(), anyLong(), anyLong()))
                    .thenThrow(new RuntimeException("Duplicate entry for key 'uk_ent_month'"));

            assertThatCode(() -> service.recordUsage(ref, 100, 100)).doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("企业名批量反查 displayNames()")
    class DisplayNames {

        /** 造一家带名字的产生企业 */
        private ProducerEnterprise namedProducer(long id, String name) {
            ProducerEnterprise enterprise = new ProducerEnterprise();
            enterprise.setId(id);
            enterprise.setEnterpriseName(name);
            return enterprise;
        }

        /** 造一家带名字的处置企业 */
        private DisposerEnterprise namedDisposer(long id, String name) {
            DisposerEnterprise enterprise = new DisposerEnterprise();
            enterprise.setId(id);
            enterprise.setEnterpriseName(name);
            return enterprise;
        }

        @Test
        @DisplayName("按类型分别查两张企业表，合并成同一份映射")
        void shouldResolveBothTypes() {
            when(producerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedProducer(2L, "丙产生企业")));
            when(disposerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedDisposer(9L, "乙处置企业")));

            Map<AiEnterpriseRef, String> names = service.displayNames(List.of(
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L),
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, 9L)));

            assertThat(names)
                    .containsEntry(new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L), "丙产生企业")
                    .containsEntry(new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, 9L), "乙处置企业")
                    .hasSize(2);
        }

        @Test
        @DisplayName("两张企业表 id 相同时不会串名字（同号不同企业）")
        void shouldKeepSameIdsApart() {
            when(producerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedProducer(1L, "产生一号")));
            when(disposerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedDisposer(1L, "处置一号")));

            Map<AiEnterpriseRef, String> names = service.displayNames(List.of(
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 1L),
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, 1L)));

            // 若身份里丢掉类型，这里会只剩一个名字（并让另一家企业显示成它）
            assertThat(names).hasSize(2);
            assertThat(names.get(new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 1L))).isEqualTo("产生一号");
            assertThat(names.get(new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, 1L))).isEqualTo("处置一号");
        }

        @Test
        @DisplayName("空输入（null / 空集合）不查库，返回空映射")
        void shouldSkipEmptyInput() {
            assertThat(service.displayNames(null)).isEmpty();
            assertThat(service.displayNames(List.of())).isEmpty();

            verify(producerEnterpriseMapper, never()).selectBatchIds(any());
            verify(disposerEnterpriseMapper, never()).selectBatchIds(any());
        }

        @Test
        @DisplayName("只查被请求的那一类：全产生企业时不碰处置企业表")
        void shouldOnlyQueryRequestedType() {
            when(producerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedProducer(2L, "丙产生企业")));

            service.displayNames(List.of(new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L)));

            verify(producerEnterpriseMapper).selectBatchIds(any());
            verify(disposerEnterpriseMapper, never()).selectBatchIds(any());
        }

        @Test
        @DisplayName("查不到的企业不出现在结果里（由调用方回退成占位文案，不在这里编名字）")
        void shouldOmitUnknownEnterprises() {
            // 企业已被删除（逻辑删除后 selectBatchIds 查不到）→ 返回空列表
            when(producerEnterpriseMapper.selectBatchIds(any())).thenReturn(List.of());

            Map<AiEnterpriseRef, String> names = service.displayNames(List.of(
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 404L)));

            assertThat(names).isEmpty();
        }

        @Test
        @DisplayName("未知类型被跳过：不查任何一张企业表，也不当成两类之一")
        void shouldIgnoreUnknownType() {
            Map<AiEnterpriseRef, String> names = service.displayNames(List.of(
                    new AiEnterpriseRef("UNKNOWN", 7L)));

            assertThat(names).isEmpty();
            verify(producerEnterpriseMapper, never()).selectBatchIds(any());
            verify(disposerEnterpriseMapper, never()).selectBatchIds(any());
        }

        @Test
        @DisplayName("重复身份只查一次（同一批里同一家企业出现多次时去重）")
        void shouldDeduplicateIds() {
            when(producerEnterpriseMapper.selectBatchIds(any()))
                    .thenReturn(List.of(namedProducer(2L, "丙产生企业")));

            Map<AiEnterpriseRef, String> names = service.displayNames(List.of(
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L),
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L),
                    new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, 2L)));

            assertThat(names).hasSize(1);

            @SuppressWarnings("rawtypes")
            ArgumentCaptor<Collection> captor = ArgumentCaptor.forClass(Collection.class);
            verify(producerEnterpriseMapper).selectBatchIds(captor.capture());
            // 三次相同的身份必须收敛成一个 IN 参数，否则企业越多 SQL 越长
            assertThat(captor.getValue()).hasSize(1).containsExactly(2L);
        }
    }
}
