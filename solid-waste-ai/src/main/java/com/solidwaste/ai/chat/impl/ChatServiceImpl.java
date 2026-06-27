package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.chat.ChatService;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * AI 智能客服实现 —— 基于 Spring AI ChatClient + QuestionAnswerAdvisor（RAG 管道）
 * 自动完成：问题向量化 → 知识库检索 Top-K → 上下文增强 → LLM 生成
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ChatClient chatClient;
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
        String question = request.getQuestion();

        // 1. 构建检索过滤条件（可选知识库范围限制）
        final String filterExpr = (request.getKbId() != null && request.getKbId() > 0)
                ? "kb_id == " + request.getKbId()
                : null;

        // 2. 使用 ChatClient 调用（QuestionAnswerAdvisor 自动完成 RAG 全流程）
        org.springframework.ai.chat.model.ChatResponse response;
        if (filterExpr != null) {
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, filterExpr))
                    .call()
                    .chatResponse();
        } else {
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .call()
                    .chatResponse();
        }

        // 3. 提取回答文本
        String answer = response.getResult().getOutput().getText();

        // 4. 从元数据中提取引用来源
        List<ChatResponseVO.SourceVO> sources = extractSources(response);

        // 5. 保存对话记录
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

        log.info("RAG 回答完成: sessionId={}, sources={}", request.getSessionId(), sources.size());
        return ChatResponseVO.builder()
                .answer(answer)
                .sources(sources)
                .sessionId(request.getSessionId())
                .build();
    }

    /**
     * 从 ChatResponse 元数据中提取检索到的文档引用
     */
    @SuppressWarnings("unchecked")
    private List<ChatResponseVO.SourceVO> extractSources(org.springframework.ai.chat.model.ChatResponse response) {
        return response.getResults().stream()
                .flatMap(gen -> {
                    // Spring AI 将检索到的文档存储在 Generation metadata 中
                    Object docsObj = gen.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
                    if (docsObj instanceof List<?> docs) {
                        return docs.stream()
                                .filter(d -> d instanceof Document)
                                .map(d -> (Document) d);
                    }
                    // 降级：打印 metadata 内容用于调试
                    log.debug("RAG metadata: {}", gen.getMetadata());
                    return java.util.stream.Stream.empty();
                })
                .map(doc -> {
                    Map<String, Object> meta = doc.getMetadata();
                    String filename = (String) meta.getOrDefault("filename", "未知文件");
                    double sim = 0.0;
                    Object simObj = meta.get("distance");
                    if (simObj instanceof Number) {
                        sim = 1.0 - ((Number) simObj).doubleValue();
                    }
                    String snippet = doc.getText();
                    if (snippet != null && snippet.length() > 100) {
                        snippet = snippet.substring(0, 100) + "...";
                    }
                    return ChatResponseVO.SourceVO.builder()
                            .filename(filename)
                            .chunkText(snippet)
                            .similarity(sim)
                            .build();
                })
                .collect(Collectors.toList());
    }
}
