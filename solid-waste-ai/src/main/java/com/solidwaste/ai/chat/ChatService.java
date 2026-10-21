package com.solidwaste.ai.chat;

import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import reactor.core.publisher.Flux;

/**
 * AI 智能客服服务接口 —— RAG 增强对话
 * <p>
 * <b>职责</b>：对外暴露「提问 → 得到带引用来源的回答」这一主能力，
 * 外加一个「清空某个用户的对话记忆」的管理动作（见 {@link #clearMemory(Long)}），
 * 屏蔽底层 RAG 管道的实现细节（向量化、向量检索、上下文增强、LLM 生成、落库）。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>单一实现</b>：当前仅 {@code com.solidwaste.ai.chat.impl.ChatServiceImpl} 一个实现，
 *       由 Spring 注入到 {@code AiController}；因为只有一条管道，
 *       不需要按条件选择实现，故未使用 {@code @Qualifier}。</li>
 *   <li><b>入参不含身份对象</b>：只接收一个 {@code userId}（未登录为 0），
 *       而不是整个登录上下文 —— 便于匿名接口与登录接口共用同一实现。</li>
 *   <li><b>接口无事务语义</b>：RAG 主流程包含外部付费 API 调用与向量库访问，
 *       不能纳入数据库事务；对话记录的落库失败也不应影响回答返回。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本方法会真实调用付费 LLM 与 Embedding 接口，
 * <b>调用方（Controller）必须自行做限流与鉴权</b>，服务层不做任何频率保护。
 */
public interface ChatService {
    /**
     * 智能客服对话 —— 问题向量化 → 知识库检索 → LLM 生成回答
     * <p>
     * 实现需保证：即使知识库检索为空，也返回模型基于自身知识生成的回答（不抛异常）；
     * 并返回最终使用的会话标识，供前端续接同一会话。
     * <p>
     * <b>多轮记忆（自 2026-09-30 起）</b>：登录用户（{@code userId > 0}）的连续提问之间
     * <b>会</b>带上历史消息，记忆按 {@code userId} 隔离并保存在进程内存中；
     * 匿名用户（{@code userId = 0}）没有记忆，每轮都是独立的 RAG。
     * 注意服务端记忆<b>不使用</b> {@code sessionId} 作为键 —— 它是前端自造的、可被冒用的值，
     * 只用于落库分组。
     * <p>
     * 注意：实现会在返回前把本次问答写入 {@code t_ai_conversation}，
     * 因此调用本方法会<b>产生数据库写入副作用</b>，不适合做「只试算不落库」的探查调用。
     *
     * @param userId  用户ID（未登录时为0）
     *                 <p>
     *                 取值范围：{@code >= 0}；{@code 0} 是匿名访客的合并身份，无法区分具体访客。
     *                 该值仅用于落库留痕，<b>不参与权限判断</b>，故传 null 也不会导致越权，
     *                 但会以 null 落库（列可空时）或触发数据库非空约束异常。
     * @param request 聊天请求
     *                 <p>
     *                 不可为 null；其中 {@code question} 可为 null（无校验注解），
     *                 {@code sessionId} 允许为 null 但实现会原样落库与回传，
     *                 建议由调用方先行补齐（Controller 已做该兜底）。
     * @return 回答 + 引用来源
     *         <p>
     *         返回对象非 null；{@code sources} 为空列表表示未检索到知识片段，
     *         此时 {@code answer} 完全来自模型自身知识。
     * @throws RuntimeException 未声明受检异常；底层 LLM / 向量库（如 Redis 连接失败、
     *         Embedding 接口超时）抛出的运行时异常会<b>原样向上冒泡</b>，
     *         由全局异常处理器兜底，调用方若要给出更友好的提示需自行捕获。
     */
    ChatResponseVO chat(Long userId, ChatRequestDTO request);

    /**
     * 流式对话的「前置检查 + 请求装配」—— 不发任何请求、不产生费用
     * <p>
     * <b>为什么单独拆出来</b>：流式接口一旦开始写 SSE，响应头就已发出，
     * 无法再返回本项目的 {@code Result{code}} 业务错误。因此所有<b>会抛业务异常</b>
     * 的检查（目前是企业配额）必须在这一步同步完成，通过了才允许开启流。
     * <p>
     * 本方法只做本地/数据库判断，<b>不调用 Embedding、不调用对话模型</b>，
     * 因此调用它本身是免费的；漏调用的后果是配额形同虚设（超限也能开始生成）。
     * <p>
     * 注意：返回值绑定了一个只能消费一次的请求构造器，见 {@link ChatStreamPlan}。
     *
     * @param userId  用户ID（未登录为0），语义与 {@link #chat} 完全一致
     * @param request 聊天请求，不可为 null；{@code sessionId} 建议由调用方先行补齐
     * @return 已通过前置检查、可直接交给 {@link #stream(ChatStreamPlan)} 的凭证
     * @throws com.solidwaste.common.BusinessException 企业当月用量已达配额上限时抛出
     *         （由全局异常处理器转成 HTTP 200 + 业务码，此时尚未开启 SSE）
     */
    ChatStreamPlan prepareStream(Long userId, ChatRequestDTO request);

    /**
     * 执行流式对话 —— 逐片返回文本，直到模型说完了或<b>订阅被取消</b>
     * <p>
     * <b>取消语义（本次改造的核心）</b>：调用方 {@code dispose()} 掉订阅后，
     * 取消信号会沿 Reactor 链向上传播，最终关闭到模型服务的 HTTP 连接 ——
     * 模型的生成<b>真的会停下</b>，而不是"前端不再显示、服务端继续算钱"。
     * 取消时本方法会做两件收尾：按已产生的用量记账、把这次提问从记忆里撤销
     * （避免留下一条没有回答的孤立提问）。
     * <p>
     * <b>正常结束</b>时依次：记账 → 落库 {@code t_ai_conversation} → 发出
     * {@link ChatStreamEvent#TYPE_DONE} 帧（携带引用来源）。
     * <p>
     * <b>⚠️ 错误位置决定前端能否读到原因</b>：模型调用失败发生在流开始<b>之后</b>，
     * 前端只会收到一个 {@link ChatStreamEvent#TYPE_ERROR} 帧，而不是 HTTP 错误码。
     *
     * @param plan {@link #prepareStream} 的返回值，不可为 null 且只能使用一次
     * @return 冷流（每次订阅都会重新发起一次真实调用），由调用方负责订阅与取消；
     *         为空流表示模型一个字都没输出（不是错误，前端会显示兜底文案）
     */
    Flux<ChatStreamEvent> stream(ChatStreamPlan plan);

    /**
     * 清空某个用户的对话记忆 —— 让 AI「忘记」与该用户的先前对话
     * <p>
     * <b>只清内存中的多轮上下文，不删除任何已落库的问答记录</b>（{@code t_ai_conversation}
     * 是不可变的历史留痕，清记忆不等于删历史）。因此本方法<b>不产生费用</b>、也不调用任何外部 API。
     * <p>
     * 存在的理由：记忆按 {@code userId} 隔离，同一用户的所有会话共享同一条记忆，
     * 若没有这个入口，前端「新建会话」只能清空界面气泡，AI 依然记得上一轮内容 ——
     * 按钮的语义会与后端行为不一致。
     *
     * @param userId 用户ID
     *               <p>
     *               必须为正数：{@code null}、{@code 0}（匿名哨兵值）或负数都<b>不做任何操作</b>并返回 false。
     *               匿名访客没有记忆，也就没有可清的东西；更重要的是，若把匿名也当成一个可清会话，
     *               任何匿名请求都能抹掉"所有匿名访客共用"的记忆。
     * @return 是否真的执行了清空
     *         <p>
     *         {@code true} 表示该用户的记忆已清空（原本没有记忆时同样返回 true，属幂等）；
     *         {@code false} 表示 userId 非法、未执行任何操作。
     */
    boolean clearMemory(Long userId);
}
