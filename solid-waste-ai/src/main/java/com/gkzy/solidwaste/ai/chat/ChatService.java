package com.gkzy.solidwaste.ai.chat;

import com.gkzy.solidwaste.ai.dto.ChatRequestDTO;
import com.gkzy.solidwaste.ai.dto.ChatResponseVO;

/**
 * AI 智能客服服务接口 —— RAG 增强对话
 */
public interface ChatService {
    /**
     * 智能客服对话 —— 问题向量化 → 知识库检索 → LLM 生成回答
     * @param userId  用户ID（未登录时为0）
     * @param request 聊天请求
     * @return 回答 + 引用来源
     */
    ChatResponseVO chat(Long userId, ChatRequestDTO request);
}
