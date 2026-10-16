package com.solidwaste.enterprise.vo;

import com.solidwaste.enterprise.entity.EnterpriseMember;

/**
 * 企业身份引用（企业模块侧的「(类型, 企业ID)」二元组）
 * <p>
 * <b>为什么必须带类型</b>：产生企业与处置企业分属
 * {@code t_producer_enterprise} 与 {@code t_disposer_enterprise} 两张表，<b>id 空间彼此独立</b>
 * —— 产生企业 1 与处置企业 1 是两家完全不同的企业。只带 id 会把它们混成一家：
 * 配额并池、成员互通、记忆会被转给"另一家公司的同名 ID"。
 * <p>
 * <b>为什么企业模块自己定义一个</b>：{@code ai} 模块里已有语义相同的
 * {@code AiEnterpriseRef}，但企业模块依赖只有 common（看不到 ai）。跨模块复用同一个类
 * 需要把它提到 common 并改动两个模块的既有代码；而这一层是纯粹的"两个字段"，重复定义的
 * 代价远小于跨模块耦合 —— 转换发生在 server 模块（唯一同时看得见两边的模块）。
 * <p>
 * <b>使用注意</b>：{@code enterpriseId} 是<b>企业ID</b>（t_producer_enterprise.id /
 * t_disposer_enterprise.id），<b>不是用户ID</b>。两者都是 {@code Long}，
 * 传错编译器不会报错，只会静默地算到另一家企业头上。
 *
 * @param enterpriseType 企业类型，取值见 {@link EnterpriseMember#TYPE_PRODUCER} /
 *                       {@link EnterpriseMember#TYPE_DISPOSER}
 * @param enterpriseId   企业ID，不可为 null
 */
public record EnterpriseRef(String enterpriseType, Long enterpriseId) {

    /**
     * 紧凑构造器 —— 拒绝残缺身份
     * <p>
     * 非法身份必须在构造时就失败：一个 {@code (null, null)} 的引用会一路传到 SQL 里变成
     * {@code WHERE enterprise_id = NULL}（永远查不到、却也不报错），
     * 最终表现为"成员列表莫名其妙是空的"。
     */
    public EnterpriseRef {
        if (enterpriseType == null || enterpriseType.isBlank()) {
            throw new IllegalArgumentException("企业类型不可为空（PRODUCER / DISPOSER）");
        }
        if (enterpriseId == null) {
            throw new IllegalArgumentException("企业ID不可为空");
        }
    }
}
