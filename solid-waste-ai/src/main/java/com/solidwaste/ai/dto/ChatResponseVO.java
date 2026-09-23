package com.solidwaste.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * AI 智能客服聊天响应 VO —— 返回给前端的对话结果（包含引用来源）
 * <p>
 * <b>职责</b>：作为 {@code POST /api/public/ai/chat} 的返回体，被包装进统一响应结构
 * {@code Result<ChatResponseVO>} 后序列化为 JSON。
 * <p>
 * <b>关键设计与约定</b>
 * <ul>
 *   <li><b>引用来源与向量元数据绑定</b>：{@code sources} 的内容来自 Spring AI
 *       {@code QuestionAnswerAdvisor} 检索到的文档元数据，其中 {@code filename} 取自
 *       向量元数据中注册为 tag 的 {@code filename} 字段；缺失时降级为「未知文件」。</li>
 *   <li><b>similarity 是换算值而非原始分数</b>：由 Redis 向量检索的 {@code distance} 用
 *       {@code 1 - distance} 得到，取值区间会受距离度量方式影响，
 *       <b>不能当作严格的余弦相似度</b>解读；只有粗排展示的意义，不要用它做阈值判断。</li>
 *   <li><b>sessionId 会原样回传</b>：无论前端是否传入，响应中的 sessionId 都是最终使用的值，
 *       前端应以此为准保存，用于后续追加同一会话。</li>
 *   <li><b>该 VO 与落库记录字段并不完全对应</b>：数据库 {@code t_ai_conversation} 存的
 *       {@code sources} 是<b>整个列表序列化后的 JSON 字符串</b>，而这里给前端的是结构化数组，
 *       二者结构不同、不要互相反序列化复用。</li>
 * </ul>
 * <p>
 * <b>使用时注意</b>：本类使用 {@code @Builder} + {@code @NoArgsConstructor} +
 * {@code @AllArgsConstructor}，注意 Lombok 的 {@code @Builder} 与手写字段默认值配合时的行为
 * （本类无字段默认值，不存在该坑）；{@code sources} 在调用方保证下恒为非 null 列表，
 * 但为空列表时表示<b>未检索到任何知识片段</b>，此时回答完全依赖模型自身知识。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatResponseVO {
    /**
     * AI 回答文本
     * <p>
     * 取自 LLM 首个 Generation 的输出；理论上可能为 null 或空白
     * （例如模型只返回推理内容或触发了内容过滤），前端需做空值兜底。
     */
    private String answer;
    /**
     * 知识库引用来源列表
     * <p>
     * 由 {@code ChatServiceImpl#extractSources} 构建，顺序与检索结果一致（相似度由高到低）。
     * 未检索到文档或元数据中不存在检索结果时为空列表，<b>不是 null</b>。
     */
    private List<SourceVO> sources;
    /**
     * 会话标识
     * <p>
     * 与请求中的 sessionId 一致；请求未带时由 Controller 生成，前端应保存该值以延续会话。
     */
    private String sessionId;

    /**
     * 知识库引用来源条目 —— 展示回答引用了哪个文档的哪个片段
     * <p>
     * 定义为静态内部类，便于在 {@code sources} 列表中以 {@code SourceVO} 直接引用；
     * 同时因为它是独立类型，落库时可以整表用 Jackson 序列化成 JSON 字符串。
     * <p>
     * 注意：三个字段都是<b>尽力而为</b>的展示信息 —— {@code filename} 缺失时是占位文案，
     * {@code similarity} 拿不到 distance 时保持 0.0，前端不应把它们当作完整可靠的元数据。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceVO {
        /**
         * 来源文件名
         * <p>
         * 取自向量元数据的 {@code filename} 字段（tag 类型），即上传时的原始文件名；
         * 元数据缺失时被替换为「未知文件」，因此该值<b>不能用于反查文档ID</b>。
         */
        private String filename;
        /**
         * 引用文本片段（截取前100字）
         * <p>
         * 超过 100 个字符会被截断并追加省略号；片段本身可能为 null（文档无文本时）。
         */
        private String chunkText;
        /**
         * 相似度得分
         * <p>
         * 由 {@code 1 - distance} 换算，理论区间大致为 0~1，但距离度量不同时可能越界；
         * 元数据中缺少 {@code distance} 时保持默认值 {@code 0.0}，
         * 因此 0.0 也可能表示「没拿到分数」而非「毫不相关」。
         */
        private Double similarity;
    }
}
