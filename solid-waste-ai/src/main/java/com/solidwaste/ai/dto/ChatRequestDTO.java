package com.solidwaste.ai.dto;

import lombok.Data;

/**
 * AI 智能客服聊天请求 DTO —— 用户发起对话时的请求参数
 * <p>
 * <b>职责</b>：承载 {@code POST /api/public/ai/chat} 的 JSON 请求体，
 * 由 Spring MVC 通过 Jackson 反序列化后交给 Controller 与
 * {@code ChatServiceImpl} 使用。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>该接口是匿名公开的</b>，因此本 DTO 中<b>没有、也不应该有 userId 字段</b> ——
 *       身份只能从 JWT 解析，若将来新增 userId 字段并直接采信，就等于把「冒用他人会话历史」
 *       的入口开放给了匿名调用方。用户身份由
 *       {@code com.solidwaste.ai.controller.AiController#currentUserIdOrAnonymous()} 兜底。</li>
 *   <li><b>kbId 的语义</b>：仅当取值 <b>大于 0</b> 时才生成 {@code kb_id == N} 的过滤表达式，
 *       传 0 或负数等同于不过滤（全库检索）。过滤字段在向量索引中注册为 numeric 类型。</li>
 *   <li><b>sessionId 允许为空</b>：为空时由 Controller 现场生成 UUID，服务层可直接假定其非空。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本类未加任何 Bean Validation 注解（{@code @NotBlank} 等），
 * {@code question} 为 null 时不会被参数校验拦下，而是继续拼进提示词发给 LLM，
 * 属于需要调用方自行保证的边界。
 *
 * @see com.solidwaste.ai.dto.ChatResponseVO 对应的响应对象
 */
@Data
public class ChatRequestDTO {
    /**
     * 用户问题
     * <p>
     * 原文直接作为 RAG 的检索 query 与 LLM 的 user message，<b>不做长度限制与内容清洗</b>。
     * 可为 null（无校验注解兜底），但 null 会导致检索与生成结果不可预期。
     */
    private String question;

    /**
     * 会话标识（前端生成，用于区分不同会话窗口）
     * <p>
     * 可为 null 或空白串：为空时 Controller 会用 {@code UUID.randomUUID()} 生成后<b>回填到本对象</b>，
     * 因此进入 Service 时该字段已经非空，且最终会随响应原样返回给前端以便续接会话。
     * 服务端不校验它是否属于当前用户。
     */
    private String sessionId;

    /**
     * 知识库ID（可选，指定则在特定知识库范围内检索）
     * <p>
     * 取值范围：null 或 {@code <= 0} 表示不加过滤（在整个向量库内检索 Top-K）；
     * {@code > 0} 时按 {@code kb_id == 该值} 过滤。注意此处<b>不校验知识库是否存在</b>，
     * 传入不存在的 ID 只会检索到空结果，而不会报错。
     */
    private Long kbId;
}
