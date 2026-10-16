package com.solidwaste.ai.memory;

import com.solidwaste.ai.quota.AiEnterpriseRef;
import com.solidwaste.ai.quota.AiQuotaPort;

/**
 * 记忆转交端口 —— 把一位员工的历史对话记忆交给同企业的另一位员工
 * <p>
 * <b>为什么是端口</b>：转交要同时做三件事 ——
 * 判定双方属于同一家企业（企业表）、确认操作人是该企业管理员（成员表）、
 * 改写记忆归属（本模块的表）。ai 模块只看得到 {@code common}，
 * 因此这里只声明能力，实现放在 {@code solid-waste-server}
 * （唯一同时看得见 ai 与 enterprise 的模块），与 {@link AiQuotaPort} 完全同构。
 *
 * <b>业务语义（由实现保证）</b>：员工离职时，管理员把其历史记忆转交给接手的人。
 * 转交后<b>原账号不再拥有这段记忆</b>（上下文整体改挂到接收方），
 * 接收方后续提问可以直接接着聊；转移条数写入审计表 {@code t_ai_memory_handover}。
 *
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>操作人取自 JWT，不经参数传入</b>：接口签名里没有 operatorId，
 *       实现从 {@code SecurityContextHolder} 读取 —— 越权者无法伪造"我是管理员"。</li>
 *   <li><b>三方必须同企业</b>：操作人、交出方、接收方都属于同一个
 *       {@link AiEnterpriseRef}。只校验"操作人是管理员"是不够的：那会让 A 企业的管理员
 *       把 B 企业员工的记忆搬走（跨企业数据泄露，且从审计上看一切"合规"）。</li>
 *   <li><b>交出方没有记忆时返回 0，不算失败</b>：新员工、从没提问过的账号都会是这样。
 *       转交仍写一条审计（{@code moved_messages = 0}），以区分"确实转过但没内容"与"没转过"。</li>
 *   <li><b>必须单条 UPDATE 原子完成</b>：先查后逐条改会在中途失败时留下
 *       "一半记忆在甲、一半在乙"的裂缝状态，上下文被腰斩且无人察觉。</li>
 *   <li><b>不能转交给自己</b>：{@code fromUserId == toUserId} 是调用方写错，
 *       必须报错而不是"转交成功、0 条"。</li>
 *   <li><b>本端口不做脱敏</b>：转交是"把上下文交给同事"，内容原样保留。
 *       这是既定产品决策（同企业内），但意味着接收方能看到交出方问过的所有内容。</li>
 * </ul>
 *
 * @see AiMemoryKeys 记忆归属的会话ID约定（转交按同一规则改写）
 */
public interface AiMemoryTransferPort {

    /**
     * 执行记忆转交
     *
     * @param fromUserId 交出方用户ID（离职员工）
     * @param toUserId   接收方用户ID（同企业同事）
     * @return 转交结果（交出方、接收方、实际搬走的条数）
     * @throws com.solidwaste.common.BusinessException 参数为空或双方相同（400）、
     *         操作人不是企业管理员（403）、任一方不属于操作人所在企业（403）、
     *         操作人无所属企业（400）
     */
    AiMemoryHandoverVO transferMemory(Long fromUserId, Long toUserId);
}
