package com.gkzy.solidwaste.ai.provider;

import java.util.List;

/**
 * LLM 厂商统一抽象接口
 * 所有 AI 模型厂商（DeepSeek、通义千问、文心一言）都实现此接口
 * 通过 application.yml 配置决定启用哪个实现
 */
public interface LlmProvider {

    /**
     * 基础对话 —— 无上下文
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @return AI 回复文本
     */
    String chat(String systemPrompt, String userMessage);

    /**
     * 带知识库上下文对话（RAG 场景）
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @param context      检索到的相关文档片段
     * @return AI 回复文本
     */
    String chatWithContext(String systemPrompt, String userMessage, List<ContextDoc> context);

    /**
     * 文本向量化（用于文档 Embedding）
     * @param text 待向量化文本
     * @return 向量数组
     */
    float[] embed(String text);

    /**
     * 知识库上下文文档片段
     */
    final class ContextDoc {
        private final String content;
        private final String source;
        private final int chunkIndex;

        public ContextDoc(String content, String source, int chunkIndex) {
            this.content = content;
            this.source = source;
            this.chunkIndex = chunkIndex;
        }

        public String content() { return content; }
        public String source() { return source; }
        public int chunkIndex() { return chunkIndex; }
    }
}
