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
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * AI 智能客服实现 —— 基于 Spring AI ChatClient + QuestionAnswerAdvisor（RAG 管道）
 * <p>
 * 核心流程（RAG 检索增强生成）：
 * <ol>
 *   <li><b>问题向量化</b>：将用户问题通过通义千问 Embedding 模型转为向量</li>
 *   <li><b>知识库检索 Top-K</b>：在 Redis VectorStore 中检索最相似的 Top-3 文档片段</li>
 *   <li><b>上下文增强</b>：将检索到的文档片段作为上下文注入 system prompt</li>
 *   <li><b>LLM 生成</b>：DeepSeek Chat 模型基于增强后的上下文生成专业回答</li>
 * </ol>
 * <p>
 * 使用 @Service 注解将其注册为 Spring Bean，通过 @RequiredArgsConstructor 实现构造器注入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    /** ChatClient 由 AiConfig 预配置，已包含 QuestionAnswerAdvisor 默认 advisor */
    private final ChatClient chatClient;
    /** AI 对话记录的 MyBatis-Plus Mapper */
    private final AiConversationMapper conversationMapper;
    /** Jackson 序列化工具，用于将引用来源转为 JSON 存储 */
    private final ObjectMapper objectMapper;

    /** 固废管理领域专用系统提示词（注入到每次 LLM 调用的 system message 中） */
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

    /**
     * 执行 RAG 增强对话流程
     * <p>
     * 完整流程：问题输入 → 构建过滤条件 → QuestionAnswerAdvisor 自动检索 →
     * LLM 生成回答 → 提取引用来源 → 保存对话记录 → 返回结果
     *
     * @param userId  用户ID（未登录为0）
     * @param request 聊天请求（包含问题、会话ID、可选的知识库范围限制）
     * @return 包含 AI 回答和引用来源的响应对象
     */
    @Override
    public ChatResponseVO chat(Long userId, ChatRequestDTO request) {
        String question = request.getQuestion();

        // 1. 构建检索过滤条件（可选知识库范围限制）
        // 如果指定了 kbId > 0，则仅在对应知识库中检索；否则在整个向量库中检索
        final String filterExpr = (request.getKbId() != null && request.getKbId() > 0)
                ? "kb_id == " + request.getKbId()
                : null;

        // 2. 调用 ChatClient，QuestionAnswerAdvisor 自动完成 RAG 全流程：
        //    问题向量化 → 向量库检索 Top-K → 上下文增强 → LLM 生成
        ChatResponse response;
        if (filterExpr != null) {
            // 带知识库范围过滤的 RAG 调用
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, filterExpr))
                    .call()
                    .chatResponse();
        } else {
            // 无过滤条件的全局 RAG 调用
            response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(question)
                    .call()
                    .chatResponse();
        }

        // 3. 从 ChatResponse 中提取 LLM 生成的回答文本
        String answer = response.getResult().getOutput().getText();

        // 4. 从元数据中提取知识库引用来源（用于前端展示引用标记）
        List<ChatResponseVO.SourceVO> sources = extractSources(response);

        // 5. 保存对话记录到数据库（便于历史查询和分析）
        AiConversation conv = new AiConversation();
        conv.setUserId(userId);
        conv.setSessionId(request.getSessionId());
        conv.setQuestion(question);
        conv.setAnswer(answer);
        try {
            // 将引用来源列表序列化为 JSON 字符串存储
            conv.setSources(objectMapper.writeValueAsString(sources));
        } catch (JsonProcessingException e) {
            // 序列化失败时存储空数组，避免整个流程中断
            conv.setSources("[]");
        }
        conv.setModel("deepseek-v4-flash");
        conversationMapper.insert(conv);

        log.info("RAG 回答完成: sessionId={}, sources={}", request.getSessionId(), sources.size());
        return ChatResponseVO.builder()
                .answer(answer)
                .sources(sources)
                .sessionId(request.getSessionId())
                .build();
    }

    /**
     * 从 ChatResponse 元数据中提取检索到的文档引用来源
     * <p>
     * Spring AI 的 QuestionAnswerAdvisor 在 RAG 流程中检索到的文档
     * 会存储在 Generation 的 metadata 中，键名为 RETRIEVED_DOCUMENTS。
     * 本方法遍历所有 Generation，提取 Document 的元信息，构建前端可展示的引用条目。
     *
     * @param response Spring AI ChatResponse（可能包含多个 Generation）
     * @return 引用来源列表，每个条目包含文件名、文本片段、相似度
     */
    @SuppressWarnings("unchecked")
    private List<ChatResponseVO.SourceVO> extractSources(ChatResponse response) {
        return response.getResults().stream()
                .flatMap(gen -> {
                    // Spring AI 将 RAG 检索到的文档存储在 Generation metadata 中
                    Object docsObj = gen.getMetadata().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
                    if (docsObj instanceof List<?> docs) {
                        // 过滤出 Document 类型的对象，转为 Stream<Document>
                        return docs.stream()
                                .filter(d -> d instanceof Document)
                                .map(d -> (Document) d);
                    }
                    // 降级：未找到检索文档时打印 metadata 用于排查
                    log.debug("RAG metadata: {}", gen.getMetadata());
                    return Stream.empty();
                })
                .map(doc -> {
                    // 从文档元数据中提取文件名
                    Map<String, Object> meta = doc.getMetadata();
                    String filename = (String) meta.getOrDefault("filename", "未知文件");
                    // 从 distance 字段计算相似度（distance 越小越相似，转为 0~1 之间的相似度值）
                    double sim = 0.0;
                    Object simObj = meta.get("distance");
                    if (simObj instanceof Number) {
                        sim = 1.0 - ((Number) simObj).doubleValue();
                    }
                    // 截取文档片段前100字用于前端预览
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
