package com.solidwaste.quota;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.solidwaste.ai.entity.AiUsageMonthly;
import com.solidwaste.ai.mapper.AiUsageMonthlyMapper;
import com.solidwaste.ai.quota.AiEnterpriseDirectoryPort;
import com.solidwaste.ai.quota.AiEnterpriseRef;
import com.solidwaste.ai.quota.AiQuotaPort;
import com.solidwaste.common.BusinessException;
import com.solidwaste.common.util.CurrentUserUtil;
import com.solidwaste.enterprise.entity.DisposerEnterprise;
import com.solidwaste.enterprise.entity.ProducerEnterprise;
import com.solidwaste.enterprise.mapper.DisposerEnterpriseMapper;
import com.solidwaste.enterprise.mapper.ProducerEnterpriseMapper;
import com.solidwaste.enterprise.service.EnterpriseMemberService;
import com.solidwaste.enterprise.vo.EnterpriseRef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * AI 计费与配额端口实现 —— 按企业计量 token 用量并在超限时拦截
 * <p>
 * <b>为什么实现放在 server 模块</b>：本类要同时做两件事 ——
 * 查企业表（enterprise 模块）与写 AI 用量表（ai 模块）。
 * {@code solid-waste-ai} 的依赖只有 common，看不到企业表；
 * {@code solid-waste-server} 是唯一同时依赖两者的模块，
 * 与 {@code com.solidwaste.tool.StatisticsTools} 放在这里的理由完全一致。
 * <p>
 * <b>企业身份怎么来的</b>：不查 {@code t_user.enterprise_id}（该列运行时代码从不写，
 * 只有 seed 脚本手工 UPDATE 过），而是<b>委托企业模块的
 * {@link EnterpriseMemberService#resolveEnterprise(Long)}</b> 做归属判定 ——
 * 它先认企业归属账号（{@code t_producer_enterprise.user_id} /
 * {@code t_disposer_enterprise.user_id}，由服务端在保存企业资料时写入，客户端无法伪造），
 * 再回退到成员表 {@code t_enterprise_member}（同一家企业的多个员工账号）。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>按 (类型, 企业ID) 计量，绝不按用户ID</b>：同一家企业的多个员工账号必须合并到同一个配额池，
 *       否则"多开账号"就是绕过配额的办法；而两张企业表的 id 空间独立，所以类型必须一起带上。</li>
 *   <li><b>月份用 Asia/Shanghai 计算</b>：不用数据库时区，避免同一套代码在 UTC 容器里跨月错位。</li>
 *   <li><b>累加是数据库侧原子操作</b>：见 {@link AiUsageMonthlyMapper#accumulate}，
 *       这里只负责传参，不做"先查后写"（并发下会丢计数）。</li>
 *   <li><b>计量失败不影响回答</b>：{@link #recordUsage} 内部吞掉异常并记 warn ——
 *       用户已经为这次回答付过钱（token 已消耗），不能因为写计量表失败而拿不到回答。</li>
 *   <li><b>脏数据不阻断对话</b>：一个用户若关联了多家企业（历史脏数据），
 *       这里取第一条并记 warn，而不是抛 {@code TooManyResultsException} 让对话 500。</li>
 *   <li><b>限额 ≤ 0 视为不限量（但仍计量）</b>：给运维留一个"只看用量、不拦人"的开关，
 *       与 {@code ai.quota.enabled=false}（完全不计量）区分开。</li>
 * </ul>
 * <p>
 * <b>已知缺口（本批未做，需要产品决策）</b>：
 * <ul>
 *   <li>embedding（知识库上传/重建向量）的用量不计入：它走的是另一条调用链，
 *       目前只覆盖对话。</li>
 * </ul>
 *
 * @see com.solidwaste.ai.quota.AiQuotaPort 端口契约（含"软上限"的取舍说明）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiQuotaServiceImpl implements AiQuotaPort, AiEnterpriseDirectoryPort {

    /** 配额结算时区 —— 与业务时区保持一致，不用数据库时区 */
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 是否启用计量与配额
     * <p>
     * 关闭时 {@link #resolve} 一律返回 null，等于"不计费也不拦截"，
     * 对话链路恢复成完全不受配额影响的行为。
     */
    @Value("${ai.quota.enabled:true}")
    private boolean quotaEnabled;

    /**
     * 每家企业每月的 token 限额（输入+输出合计）
     * <p>
     * 默认 100 万 token，是"够正常企业用、又能挡住跑飞脚本"的量级。
     * <b>取值 ≤ 0 表示不限量但仍计量</b>。
     */
    @Value("${ai.quota.monthly-tokens:1000000}")
    private long monthlyTokens;

    /**
     * 企业成员与归属判定（唯一权威入口）
     * <p>
     * 把"用户 → 企业"的判定收敛到企业模块一处：归属账号优先、成员表回退。
     * 本类只负责"按企业计量与拦截"，不重复实现归属规则 ——
     * 两处各写一套的必然结果是某天出现"员工的用量记到了别家企业头上"这种查不出来的账目错误。
     */
    private final EnterpriseMemberService memberService;
    /**
     * 产生企业与处置企业 Mapper —— <b>只用于管理端报表反查企业名</b>（见 {@link #displayNames}）。
     * <p>
     * 注意它们<b>不再参与归属解析</b>：那件事已收敛到 {@link EnterpriseMemberService}，
     * 两处各写一套的必然结果是某天出现"员工的用量记到了别家企业头上"这种查不出来的账目错误。
     */
    private final ProducerEnterpriseMapper producerEnterpriseMapper;
    private final DisposerEnterpriseMapper disposerEnterpriseMapper;
    private final AiUsageMonthlyMapper usageMapper;

    /**
     * 解析本次对话应归属的企业
     * <p>
     * 只认 JWT 里的角色（{@link CurrentUserUtil#getRoleOrNull()}）：管理员是平台方，
     * 不该占用任何企业的额度，因此直接返回 null → 不计量；匿名（Controller 用 0 表示）同理。
     * 真正的归属判定交给 {@link EnterpriseMemberService}，本类只做角色过滤与类型转换。
     */
    @Override
    public AiEnterpriseRef resolve(Long userId) {
        if (!quotaEnabled) {
            return null;
        }
        // 匿名访客（Controller 用 0 表示）与非法身份：没有企业可归属
        if (userId == null || userId <= 0) {
            return null;
        }
        String role = CurrentUserUtil.getRoleOrNull();
        if (!AiEnterpriseRef.TYPE_PRODUCER.equals(role) && !AiEnterpriseRef.TYPE_DISPOSER.equals(role)) {
            // ADMIN 或角色缺失：平台自用，不计入任何企业额度
            log.debug("当前身份没有可归属的企业，AI 用量不计量: userId={}, role={}", userId, role);
            return null;
        }
        EnterpriseRef ref = memberService.resolveEnterprise(userId);
        if (ref == null) {
            // 账号已注册但还没完善企业资料、或既不是归属账号也不是任何企业的成员：
            // 都属于正常状态，不计量即可（不是错误，因此不抛异常）
            log.debug("账号尚未归属任何企业，AI 用量不计量: userId={}, role={}", userId, role);
            return null;
        }
        return new AiEnterpriseRef(ref.enterpriseType(), ref.enterpriseId());
    }

    /**
     * 前置配额检查
     * <p>
     * 只做"当前快照是否已超限"的判断，不做预留：并发请求可能同时通过检查而略微超出。
     * 这是刻意的取舍（见 {@link AiQuotaPort} 的"软上限"说明）——
     * 精确配额需要分布式预留与回滚，复杂度远超收益。
     */
    @Override
    public void assertWithinQuota(AiEnterpriseRef enterprise) {
        if (enterprise == null || !quotaEnabled) {
            return;
        }
        if (monthlyTokens <= 0) {
            // 限额 ≤ 0 = 只看用量不拦人
            return;
        }
        long used = usedTokens(enterprise);
        if (used >= monthlyTokens) {
            log.warn("AI 用量已达上限，拒绝本次对话: enterprise={}/{}, used={}, limit={}",
                    enterprise.type(), enterprise.id(), used, monthlyTokens);
            // 注意：BusinessException 由全局处理器转成响应体 code=429，HTTP 状态仍是 200
            // （项目约定：业务失败走 HTTP 200 + 业务码，只有限流是 HTTP 429）
            throw new BusinessException(429,
                    "本月 AI 用量已达上限（已用 " + used + " / 限额 " + monthlyTokens + " tokens），"
                            + "下月自动恢复，如需调整配额请联系平台管理员");
        }
    }

    /**
     * 事后计量 —— 累加本次真实用量
     * <p>
     * <b>任何异常都在这里被吞掉</b>：走到这一步时回答已经生成、费用已经产生，
     * 为了写一条统计记录而让用户拿不到回答是不划算的。
     */
    @Override
    public void recordUsage(AiEnterpriseRef enterprise, int promptTokens, int completionTokens) {
        if (enterprise == null || !quotaEnabled) {
            return;
        }
        long prompt = Math.max(promptTokens, 0);
        long completion = Math.max(completionTokens, 0);
        try {
            usageMapper.accumulate(enterprise.type(), enterprise.id(), currentMonth(), prompt, completion);
        } catch (RuntimeException e) {
            // 只记异常摘要，不打整个堆栈：计量失败是运维关注点，不是业务错误
            log.warn("AI 用量计量写入失败（不影响本次回答）: enterprise={}/{}, prompt={}, completion={}, cause={}",
                    enterprise.type(), enterprise.id(), prompt, completion, e.toString());
        }
    }

    /**
     * 查询某企业本月已用 token（输入 + 输出）
     *
     * @return 已用 token；本月还没有任何记录时返回 0
     */
    long usedTokens(AiEnterpriseRef enterprise) {
        AiUsageMonthly usage = usageMapper.selectOne(Wrappers.<AiUsageMonthly>lambdaQuery()
                .eq(AiUsageMonthly::getEnterpriseType, enterprise.type())
                .eq(AiUsageMonthly::getEnterpriseId, enterprise.id())
                .eq(AiUsageMonthly::getStatMonth, currentMonth()));
        if (usage == null) {
            return 0L;
        }
        // 两列在库里都是 NOT NULL DEFAULT 0，这里的 null 判空只是防御历史数据
        long prompt = usage.getPromptTokens() == null ? 0L : usage.getPromptTokens();
        long completion = usage.getCompletionTokens() == null ? 0L : usage.getCompletionTokens();
        return prompt + completion;
    }

    /**
     * 当前统计月份（Asia/Shanghai），格式 {@code yyyy-MM}
     */
    String currentMonth() {
        return YearMonth.now(ZONE).toString();
    }

    /**
     * 批量反查企业名 —— 供管理端用量报表展示
     * <p>
     * 放在本类而不是另开一个实现类：它用的是与配额同一套企业身份规则
     * （类型区分 id 空间、按 id 批量查），拆开只会把同样的两个 Mapper 注入两遍，
     * 且两处的类型判断容易走偏。
     * <p>
     * <b>查不到的企业不会出现在返回结果里</b>（企业已删除、或 ID 与类型不匹配），
     * 由调用方回退成占位文案 —— 在这里编一个假名字会让"企业已删"对管理员不可见。
     * <p>
     * 用 {@code selectBatchIds} 一次查一批，避免报表逐行查库（一个月有多少家企业就查多少次）；
     * 逻辑删除条件由 MyBatis-Plus 依据实体的 {@code @TableLogic} 自动追加，
     * 因此已删除的企业天然查不到、也就自然缺席。
     *
     * @param enterprises 待翻译的企业身份集合；允许为 null 或空
     * @return 企业身份 → 企业名（可能为空 Map，不会为 null）
     */
    @Override
    public Map<AiEnterpriseRef, String> displayNames(Collection<AiEnterpriseRef> enterprises) {
        if (enterprises == null || enterprises.isEmpty()) {
            // 该月没有用量：不为一份空报表去查企业表
            return Map.of();
        }
        Set<Long> producerIds = new HashSet<>();
        Set<Long> disposerIds = new HashSet<>();
        for (AiEnterpriseRef ref : enterprises) {
            if (ref == null) {
                continue;
            }
            if (AiEnterpriseRef.TYPE_PRODUCER.equals(ref.type())) {
                producerIds.add(ref.id());
            } else if (AiEnterpriseRef.TYPE_DISPOSER.equals(ref.type())) {
                disposerIds.add(ref.id());
            } else {
                // 未知类型既查不到名字，也不该被当成两类之一；留痕而不是静默丢弃
                log.warn("未知的企业类型，无法反查企业名: type={}, id={}", ref.type(), ref.id());
            }
        }
        Map<AiEnterpriseRef, String> names = new HashMap<>();
        if (!producerIds.isEmpty()) {
            for (ProducerEnterprise enterprise : producerEnterpriseMapper.selectBatchIds(producerIds)) {
                names.put(new AiEnterpriseRef(AiEnterpriseRef.TYPE_PRODUCER, enterprise.getId()),
                        enterprise.getEnterpriseName());
            }
        }
        if (!disposerIds.isEmpty()) {
            for (DisposerEnterprise enterprise : disposerEnterpriseMapper.selectBatchIds(disposerIds)) {
                names.put(new AiEnterpriseRef(AiEnterpriseRef.TYPE_DISPOSER, enterprise.getId()),
                        enterprise.getEnterpriseName());
            }
        }
        return names;
    }

}
