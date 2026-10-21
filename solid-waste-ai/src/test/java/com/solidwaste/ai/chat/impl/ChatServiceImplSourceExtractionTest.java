package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.mapper.AiConversationMapper;
import com.solidwaste.ai.memory.MybatisChatMemoryRepository;
import com.solidwaste.ai.quota.AiQuotaPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code ChatServiceImpl} 引用来源提取的<b>回归测试</b>
 * <p>
 * <b>为什么需要这个测试类</b>：曾经存在一个只有真实链路才暴露得出来的缺陷 ——
 * {@code extractSources} 从 {@code Generation} 自身的 metadata 里取检索结果，
 * 而 {@code QuestionAnswerAdvisor} 实际写在<b>响应级</b> metadata 里，两者不是同一个容器，
 * 导致引用来源<b>恒为空</b>。回答内容本身是对的（所以"看起来能用"），
 * 空引用来源也不会抛任何异常（所以"不报错"），单元测试如果只 mock 掉
 * {@code ChatClient} 就永远发现不了 —— mock 出来的响应里根本没有真实元数据。
 * <p>
 * <b>本测试的做法</b>：不 mock ChatClient，而是组装一条<b>真实的 advisor 调用链</b>：
 * <pre>
 * ChatServiceImpl → 真实 ChatClient → 真实 QuestionAnswerAdvisor → 打桩 VectorStore / ChatModel
 * </pre>
 * 此时"检索结果到底被写进哪一层元数据"完全由 Spring AI 框架代码决定，
 * 本测试只负责断言最终能取出来。因此它锁定的不是"我的理解"，而是<b>框架的真实行为</b>；
 * 将来升级 Spring AI 若改了写入层级，这个测试会立刻失败并提示需要同步修改提取逻辑。
 * <p>
 * <b>完全离线</b>：VectorStore 与 ChatModel 都是打桩的，不产生任何外部 API 调用与费用。
 */
@DisplayName("ChatServiceImpl 引用来源提取（真实 advisor 链路）")
class ChatServiceImplSourceExtractionTest {

    /**
     * 真实链路：引用来源能被正确提取出来
     * <p>
     * 这是缺陷的直接回归用例 —— 修复前 {@code sources} 恒为空，修复后应取出两个片段。
     * 同时校验 metadata 到 VO 的字段映射：filename、distance → similarity、文本截断。
     */
    @Test
    @DisplayName("能从真实 QuestionAnswerAdvisor 链路中提取出引用来源")
    void shouldExtractSourcesFromRealAdvisorChain() {
        Document doc1 = new Document("工业固废包括冶炼渣、粉煤灰等，需分类贮存。",
                Map.of("filename", "工业固废分类标准.pdf", "distance", 0.12));
        // kb_id 刻意写成字符串：真实 Redis 向量库里 tag 类型元数据取出来就是字符串
        Document doc2 = new Document("危险废物转移须执行电子联单制度。",
                Map.of("filename", "危废管理规范.docx", "distance", 0.35, "kb_id", "2"));

        ChatServiceImpl service = newServiceReturning(List.of(doc1, doc2), "工业固废需分类贮存。");

        ChatResponseVO result = service.chat(1L, buildRequest("工业固废怎么处理？", "it-session-1", null));

        assertThat(result.getAnswer()).isEqualTo("工业固废需分类贮存。");
        assertThat(result.getSources())
                .as("引用来源不应再是空列表")
                .hasSize(2)
                .extracting(ChatResponseVO.SourceVO::getFilename)
                .containsExactly("工业固废分类标准.pdf", "危废管理规范.docx");
        // distance 0.12 → similarity 1 - 0.12 = 0.88
        assertThat(result.getSources().get(0).getSimilarity()).isCloseTo(0.88, within(1e-9));
        assertThat(result.getSources().get(0).getChunkText()).isEqualTo("工业固废包括冶炼渣、粉煤灰等，需分类贮存。");
    }

    /**
     * 知识库无命中：返回空列表且不抛异常
     * <p>
     * 空检索结果是<b>正常业务场景</b>（知识库没有相关内容），不是错误，
     * 因此必须安静地返回空列表，而不能抛异常或产生错误日志。
     */
    @Test
    @DisplayName("知识库无命中时返回空列表且不抛异常")
    void shouldReturnEmptySourcesWhenNothingRetrieved() {
        ChatServiceImpl service = newServiceReturning(List.of(), "该问题暂未收录相关知识。");

        ChatResponseVO result = service.chat(1L, buildRequest("无关问题", "it-session-2", null));

        assertThat(result.getSources()).isNotNull().isEmpty();
    }

    /**
     * 文档缺少 filename 与 distance 时的降级行为
     * <p>
     * 二者都是"尽力而为"的展示信息：文件名缺失要给占位文案（不能是 null，否则前端展示空白），
     * 距离缺失要保持 0.0（表示"没拿到分数"，而不是"毫不相关"）。
     */
    @Test
    @DisplayName("文档缺少 filename / distance 时降级为占位文案与 0.0")
    void shouldDegradeGracefullyWhenMetadataMissing() {
        Document bare = new Document("没有元数据的片段", Map.of());

        ChatServiceImpl service = newServiceReturning(List.of(bare), "兜底回答");

        ChatResponseVO result = service.chat(1L, buildRequest("问题", "it-session-3", null));

        assertThat(result.getSources()).hasSize(1);
        assertThat(result.getSources().get(0).getFilename()).isEqualTo("未知文件");
        assertThat(result.getSources().get(0).getSimilarity()).isEqualTo(0.0);
    }

    /**
     * 超长片段被截断为前 100 字 + 省略号
     * <p>
     * 只影响前端预览展示，向量库中的原文不受影响。
     */
    @Test
    @DisplayName("超长片段截断为前 100 字并追加省略号")
    void shouldTruncateLongChunkText() {
        String longText = "固".repeat(150);
        Document longDoc = new Document(longText, Map.of("filename", "长文档.pdf", "distance", 0.5));

        ChatServiceImpl service = newServiceReturning(List.of(longDoc), "回答");

        ChatResponseVO result = service.chat(1L, buildRequest("问题", "it-session-4", null));

        String chunk = result.getSources().get(0).getChunkText();
        assertThat(chunk).hasSize(100 + 3).endsWith("...");
        assertThat(chunk).startsWith("固".repeat(100));
    }

    /**
     * 指定 kbId 时，过滤表达式被传给 advisor（走带过滤的那条分支）
     * <p>
     * 顺带覆盖 {@code chat()} 中"带知识库过滤"的分支 —— 该分支同样要能提取到引用来源。
     */
    @Test
    @DisplayName("带 kbId 过滤的分支同样能提取引用来源")
    void shouldExtractSourcesWhenKbIdFilterApplied() {
        Document doc = new Document("建筑垃圾应就近资源化利用。",
                Map.of("filename", "建筑垃圾管理办法.pdf", "distance", 0.2));

        ChatServiceImpl service = newServiceReturning(List.of(doc), "建筑垃圾应就近利用。");

        ChatResponseVO result = service.chat(1L, buildRequest("建筑垃圾怎么处理？", "it-session-5", 2L));

        assertThat(result.getSources())
                .hasSize(1)
                .extracting(ChatResponseVO.SourceVO::getFilename)
                .containsExactly("建筑垃圾管理办法.pdf");
    }

    // ==================== 测试装配 ====================

    /**
     * 组装一条真实的 advisor 调用链，只对最外层的两个外部依赖打桩
     * <p>
     * 刻意<b>不</b>对 {@code ChatClient} / {@code QuestionAnswerAdvisor} 打桩：
     * 它们正是被测的逻辑所在（检索结果写进哪一层元数据）。
     *
     * @param retrieved 向量库本次"检索"返回的文档
     * @param answer    打桩的对话模型固定回答
     */
    private ChatServiceImpl newServiceReturning(List<Document> retrieved, String answer) {
        VectorStore vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(retrieved);

        QuestionAnswerAdvisor advisor = QuestionAnswerAdvisor.builder(vectorStore)
                .searchRequest(SearchRequest.builder().topK(3).build())
                .build();

        // 同一个模型对象既充当"回答的模型"，也充当"提供配置模型名的模型"：
        // ChatServiceImpl 需要用后者把实际模型名写进对话记录
        FixedAnswerChatModel chatModel = new FixedAnswerChatModel(answer);
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(advisor)
                .build();

        // 记忆相关依赖用真实实现（内存窗口记忆，不出网）：本测试的 userId=1 会走
        // 「登录用户挂记忆 advisor」那条分支，用 mock 反而测不到真实链路
        ChatMemory chatMemory = MessageWindowChatMemory.builder().maxMessages(10).build();
        // 企业配额端口用桩：resolve 返回 null（不计量），避免把计费逻辑混进本类
        return new ChatServiceImpl(chatClient, chatModel,
                mock(AiConversationMapper.class), new ObjectMapper(),
                chatMemory, MessageChatMemoryAdvisor.builder(chatMemory).build(),
                mock(AiQuotaPort.class), mock(MybatisChatMemoryRepository.class));
    }

    private ChatRequestDTO buildRequest(String question, String sessionId, Long kbId) {
        ChatRequestDTO request = new ChatRequestDTO();
        request.setQuestion(question);
        request.setSessionId(sessionId);
        request.setKbId(kbId);
        return request;
    }

    /**
     * 固定回答的对话模型桩 —— 替代真实 DeepSeek 调用，保证测试离线且零费用
     * <p>
     * 只实现 {@code call(Prompt)}；{@code stream(...)} 使用 {@link ChatModel} 的默认实现
     * （抛 {@code UnsupportedOperationException}），因为本项目对话走的是同步 {@code call()}。
     */
    private static final class FixedAnswerChatModel implements ChatModel {

        private final String answer;

        private FixedAnswerChatModel(String answer) {
            this.answer = answer;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return ChatResponse.builder()
                    .generations(List.of(new Generation(new AssistantMessage(this.answer))))
                    .build();
        }

        /**
         * 提供"配置中的模型名"，供 {@code ChatServiceImpl#resolveModelName} 读取
         * <p>
         * 不打桩成空实现：本类要同时扮演"真实对话模型"，而真实的对话模型
         * （如自动装配的 {@code OpenAiChatModel}）一定带着 yml 配置的模型名。
         */
        @Override
        public org.springframework.ai.chat.prompt.ChatOptions getDefaultOptions() {
            return org.springframework.ai.openai.OpenAiChatOptions.builder()
                    .model("test-chat-model")
                    .build();
        }
    }
}
