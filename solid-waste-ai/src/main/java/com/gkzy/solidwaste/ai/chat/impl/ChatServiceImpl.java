package com.gkzy.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gkzy.solidwaste.ai.chat.ChatService;
import com.gkzy.solidwaste.ai.dto.ChatRequestDTO;
import com.gkzy.solidwaste.ai.dto.ChatResponseVO;
import com.gkzy.solidwaste.ai.entity.AiConversation;
import com.gkzy.solidwaste.ai.knowledge.EmbeddingService;
import com.gkzy.solidwaste.ai.knowledge.VectorStoreService;
import com.gkzy.solidwaste.ai.mapper.AiConversationMapper;
import com.gkzy.solidwaste.ai.provider.LlmProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * AI 智能客服实现 —— RAG 增强回答
 * 核心流程：问题向量化 → 知识库检索 Top-K → 构建上下文 → LLM 生成回答 → 保存记录
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final LlmProvider llmProvider;
    private final EmbeddingService embeddingService;
    private final VectorStoreService vectorStoreService;
    private final AiConversationMapper conversationMapper;
    private final ObjectMapper objectMapper;

    /** 固废管理领域专用系统提示词 */
    private static final String SYSTEM_PROMPT = """
            你是京津冀固废综合管理平台的 AI 智能助手，专门解答固体废物管理相关问题。
            你的知识范围包括：
            - 固废分类标准（工业固废、建筑垃圾、生活垃圾、危险废物）
            - 固废处理方式（回收、填埋、焚烧、资源化利用）
            - 固废相关政策法规（京津冀地区）
            - 平台使用帮助（固废发布、处置交易、运输路线等）

            请使用简洁、专业的语言回答，优先引用知识库中的内容。
            如果问题超出你的知识范围，请如实告知用户。
            """;

    @Override
    public ChatResponseVO chat(Long userId, ChatRequestDTO request) {
        Long kbId = request.getKbId() != null ? request.getKbId() : 0L;
        String question = request.getQuestion();

        // 1. 问题向量化 —— 将用户问题转为向量
        float[] queryVec = embeddingService.embed(question);

        // 2. 从知识库检索 Top-3 相关片段
        List<VectorStoreService.SearchResult> searchResults = vectorStoreService.search(kbId, queryVec, 3);

        // 3. 构建 LLM 上下文文档列表
        List<LlmProvider.ContextDoc> contextDocs = searchResults.stream()
                .map(r -> new LlmProvider.ContextDoc(r.text(), r.filename(), r.chunkIdx()))
                .collect(Collectors.toList());

        // 4. 调用 LLM 生成回答（有上下文用 RAG 模式，无上下文用基础对话）
        String answer;
        if (contextDocs.isEmpty()) {
            answer = llmProvider.chat(SYSTEM_PROMPT, question);
        } else {
            answer = llmProvider.chatWithContext(SYSTEM_PROMPT, question, contextDocs);
        }

        // 5. 构建引用来源列表（文本截取前100字，避免响应过长）
        List<ChatResponseVO.SourceVO> sources = searchResults.stream()
                .map(r -> ChatResponseVO.SourceVO.builder()
                        .filename(r.filename())
                        .chunkText(r.text().length() > 100 ? r.text().substring(0, 100) + "..." : r.text())
                        .similarity(r.similarity())
                        .build())
                .collect(Collectors.toList());

        // 6. 保存对话记录到数据库
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setSessionId(request.getSessionId());
        conv.setQuestion(question);
        conv.setAnswer(answer);
        try {
            conv.setSources(objectMapper.writeValueAsString(sources));
        } catch (JsonProcessingException e) {
            conv.setSources("[]");
        }
        conv.setModel("deepseek-chat");
        conversationMapper.insert(conv);

        return ChatResponseVO.builder()
                .answer(answer)
                .sources(sources)
                .sessionId(request.getSessionId())
                .build();
    }
}
