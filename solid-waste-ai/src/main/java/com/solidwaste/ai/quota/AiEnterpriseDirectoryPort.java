package com.solidwaste.ai.quota;

import java.util.Collection;
import java.util.Map;

/**
 * 企业名录端口 —— 把「(类型, 企业ID)」批量翻译成给人看的名字
 * <p>
 * <b>为什么单独一个接口，而不是塞进 {@link AiQuotaPort}</b>：计费拦截与"显示名字"是两个不同的关注点，
 * 生命周期也不一样 —— 前者在每次对话的付费链路上、必须极快；后者只在管理端看报表时被调用。
 * 混在一个接口里会让 {@code ChatServiceImpl} 依赖上一个它完全用不到的能力。
 * <p>
 * <b>为什么实现不在 ai 模块</b>：企业表在 enterprise 模块，ai 模块只依赖 common，看不到它们。
 * 与 {@link AiQuotaPort} 一样是依赖倒置，实现放在 server 模块
 * （同一个类实现两个端口，因为它们查的是同样两张表、用的是同一套身份规则）。
 *
 * <b>契约</b>
 * <ul>
 *   <li><b>允许缺项</b>：只有查到的企业才放进返回值。查不到（企业已被删除、ID 属于别的类型）
 *       必须<b>缺席</b>而不是编一个假名字 —— "企业已删"这件事本身要对管理员可见，
 *       由调用方回退成占位文案。</li>
 *   <li><b>不返回 null</b>：查不到就返回空 Map，调用方不必再判空。</li>
 *   <li><b>空输入不查库</b>：传空集合直接返回空 Map，避免在"这个月没有用量"时白跑一次企业表查询。</li>
 * </ul>
 */
public interface AiEnterpriseDirectoryPort {

    /**
     * 批量反查企业名
     *
     * @param enterprises 待翻译的企业身份集合；可以为 null 或空
     * @return 企业身份 → 企业名；查不到的键不会出现在结果里（不为 null）
     */
    Map<AiEnterpriseRef, String> displayNames(Collection<AiEnterpriseRef> enterprises);
}
