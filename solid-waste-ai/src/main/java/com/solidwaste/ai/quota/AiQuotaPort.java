package com.solidwaste.ai.quota;

/**
 * AI 计费与配额端口 —— 「这次对话算在哪家企业头上、还能不能用」的唯一入口
 * <p>
 * <b>为什么是接口而不是直接实现</b>：本接口属于 ai 模块，而"用户属于哪家企业"必须查
 * {@code t_producer_enterprise} / {@code t_disposer_enterprise}（enterprise 模块）
 * 并依赖 JWT 里的角色（common 模块）。ai 模块的依赖只有 common，
 * <b>看不到企业表</b>。因此这里只声明能力，实现放在 server 模块 ——
 * 那是唯一能同时看到 ai 与 enterprise 的模块。
 * 同一套依赖倒置在本工程已有先例：{@code com.solidwaste.ai.tool.AiTool}（接口在 ai 模块）
 * 与 {@code com.solidwaste.tool.StatisticsTools}（实现在 server 模块）。
 * <p>
 * <b>调用顺序是有约束的</b>：先 {@link #resolve}、再 {@link #assertWithinQuota}、
 * 最后（拿到模型响应后）{@link #recordUsage}。前两步必须在<b>付费调用之前</b>完成，
 * 否则超限的企业照样会产生真实费用，配额就失去了意义。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>不计量 = 返回 null</b>：匿名访客（{@code userId} 为 null / 0）、管理员、
 *       以及尚未完善企业资料的账号都拿不到企业身份，此时返回 {@code null}
 *       且后续两个方法对 {@code null} 一律<b>静默放行</b>（不抛异常、不写库）。
 *       这让匿名路径保持字节级不变 —— 匿名接口仍然只受 Controller 的 IP 限流保护。</li>
 *   <li><b>配额是「软上限」</b>：{@link #assertWithinQuota} 只做前置快照检查，
 *       并发请求可能同时通过检查从而略微超出限额；这是刻意的取舍 ——
 *       精确配额需要分布式预留/回滚，复杂度远超收益。真实用量以 {@link #recordUsage}
 *       累加出的数据为准，而不是以"是否被拦截"为准。</li>
 *   <li><b>计量失败不能影响回答返回</b>：实现方在 {@link #recordUsage} 内部必须自行吞掉异常并记日志。
 *       用户已经为这次回答付了钱（token 已经消耗），不能因为写计量表失败而拿不到回答 ——
 *       这与 {@code ChatService} javadoc 中「落库失败不应影响回答返回」是同一条约定。</li>
 *   <li><b>本端口不做鉴权</b>：它只回答"算谁的钱"，不回答"能不能问"。</li>
 * </ul>
 *
 * @see AiEnterpriseRef 企业身份值对象（必须带 type，否则两张企业表会撞号）
 */
public interface AiQuotaPort {

    /**
     * 解析本次请求应归属的企业
     * <p>
     * 身份来源是 JWT（角色）与用户ID，<b>绝不接受客户端传入企业ID</b>。
     *
     * @param userId 当前登录用户ID；匿名传 null 或 0
     * @return 企业身份；无法确定时返回 {@code null}（匿名 / 管理员 / 未完善企业资料）
     */
    AiEnterpriseRef resolve(Long userId);

    /**
     * 前置配额检查 —— 超出限额则抛异常，调用方据此在付费调用之前终止
     *
     * @param enterprise 企业身份；{@code null} 表示不计量，直接放行
     * @throws com.solidwaste.common.BusinessException 已达上限（code=429）。
     *         注意该异常由全局处理器转成响应体 code=429，<b>HTTP 状态仍是 200</b>，前端需按业务码判断
     */
    void assertWithinQuota(AiEnterpriseRef enterprise);

    /**
     * 事后计量 —— 把本次真实 token 用量累加到企业当月用量
     * <p>
     * 无法获得 token 用量时（部分 OpenAI 兼容实现不返回 usage）传 0：
     * 此时请求数仍会 +1，避免"配额被绕过"完全静默。
     *
     * @param enterprise   企业身份；{@code null} 表示不计量，直接返回
     * @param promptTokens 输入 token，负数按 0 处理
     * @param completionTokens 输出 token，负数按 0 处理
     */
    void recordUsage(AiEnterpriseRef enterprise, int promptTokens, int completionTokens);
}
