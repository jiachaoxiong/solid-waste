package com.solidwaste.ai.quota;

/**
 * AI 企业身份引用 —— 「(类型, 企业ID)」二元组
 * <p>
 * <b>为什么必须带类型</b>：产生企业与处置企业分别存放在
 * {@code t_producer_enterprise} 与 {@code t_disposer_enterprise} 两张表，
 * <b>id 空间彼此独立</b> —— 产生企业 1 与处置企业 1 是两家完全不同的企业。
 * 若只用 {@code enterpriseId} 作为配额键，这两家企业会被合并进同一个配额池：
 * 一家企业消耗额度会让另一家被拒绝服务，且账单无法归因。
 * <p>
 * <b>为什么是 record</b>：它只承载身份、不含行为，作为不可变值对象在端口方法间传递；
 * JDK 21 的 record 自动提供 {@code equals/hashCode}，可直接作为 Map 的键使用。
 * <p>
 * <b>使用注意</b>：{@code id} 是<b>企业ID</b>（t_producer_enterprise.id / t_disposer_enterprise.id），
 * <b>不是用户ID</b>。两者都是 {@code Long}，编译器无法区分 —— 传错不会报错，
 * 只会静默产生一条永远对不上的计量行。
 *
 * @param type 企业类型，取值见 {@link #TYPE_PRODUCER} / {@link #TYPE_DISPOSER}
 * @param id   企业ID（对应类型表的主键），不可为 null
 */
public record AiEnterpriseRef(String type, Long id) {

    /** 产生企业 —— 对应 t_producer_enterprise */
    public static final String TYPE_PRODUCER = "PRODUCER";

    /** 处置企业 —— 对应 t_disposer_enterprise */
    public static final String TYPE_DISPOSER = "DISPOSER";

    /**
     * 紧凑构造器 —— 拒绝残缺身份
     * <p>
     * 非法身份必须在构造时就失败，而不是等到写库：一条 {@code (null, null)} 的计量行
     * 会污染统计、且无法与任何企业对应。这也是把校验放在值对象里（而非调用方）的原因 ——
     * 任何构造路径都绕不过去。
     */
    public AiEnterpriseRef {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("企业类型不可为空（PRODUCER / DISPOSER）");
        }
        if (id == null) {
            throw new IllegalArgumentException("企业ID不可为空");
        }
    }
}
