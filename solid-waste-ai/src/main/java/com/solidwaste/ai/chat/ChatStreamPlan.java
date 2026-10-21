package com.solidwaste.ai.chat;

import com.solidwaste.ai.quota.AiEnterpriseRef;
import org.springframework.ai.chat.client.ChatClient;

/**
 * 一次流式对话的「已通过前置检查、尚未开始生成」的中间产物
 * <p>
 * <b>为什么要把 {@link #spec()} 与前置检查拆成两步</b>：
 * 流式接口一旦开始向客户端写 SSE，HTTP 响应头就已经发出，此后<b>不可能再改回</b>
 * 一个 {@code Result{code:xxx}} 的 JSON 响应。而本项目的约定是"业务失败返回
 * HTTP 200 + 业务码"，配额超限、参数非法都必须走那条路。
 * 因此把「会抛业务异常的检查」（配额）留在 {@code prepareStream} 里同步执行，
 * 等它通过了才创建 {@code SseEmitter}。这个顺序一旦颠倒，用户会在配额用尽时
 * 收到一个空的流，而不是一句"本月 AI 用量已达上限"。
 * <p>
 * <b>为什么不是不可变的值对象</b>：{@link #spec()} 是 Spring AI 的请求构造器句柄，
 * 只能被消费一次（调用 {@code stream()} 之后不可复用）。本对象因此是"一次性凭证"，
 * 由 {@code AiController} 在同一个请求内创建并立即使用，不缓存、不跨请求传递。
 *
 * @param userId         提问者用户ID（匿名时为 0），用于落库留痕
 * @param question       原始问题文本，用于落库与被中止时撤销记忆条目
 * @param sessionId      会话ID（已由调用方补齐 UUID），用于落库与回传给前端
 * @param tenant         本次对话归属的企业；null 表示不计量（匿名/管理员/未完善企业资料）
 * @param conversationId 记忆会话ID（形如 {@code user:<id>}）；null 表示本轮不挂记忆（匿名）
 * @param spec           已组装好 RAG 过滤与记忆 advisor 的请求构造器，尚未发起调用
 */
public record ChatStreamPlan(
        Long userId,
        String question,
        String sessionId,
        AiEnterpriseRef tenant,
        String conversationId,
        ChatClient.ChatClientRequestSpec spec) {
}
