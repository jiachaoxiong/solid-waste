package com.solidwaste.ai.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code AiConfig} 的 RAG 装配测试 —— 守住"检索参数真的来自配置"
 * <p>
 * <b>为什么需要它</b>：{@code topK} 与 {@code similarityThreshold} 曾经是写死在代码里的
 * {@code SearchRequest.builder().topK(3)}，而 Spring AI 的相似度阈值<b>默认值是"全部接受"</b>
 * （{@code SIMILARITY_THRESHOLD_ACCEPT_ALL} = 0.0）。这意味着任何与知识库无关的问题
 * （"今天天气怎么样"）都会被硬塞 3 个"最相似但不相关"的片段进提示词，
 * 再叠加系统提示词里"优先引用知识库"的要求，等于鼓励模型拿无关材料编答案。
 * <p>
 * 本测试不 mock {@code ChatClient}，而是走<b>真实的 advisor 调用链</b>，
 * 拦截向量库收到的那个 {@link SearchRequest} —— 因此它验证的是"模型实际会用什么参数检索"，
 * 而不是"我读到的配置值是多少"。
 * <p>
 * 反事实：把 {@code .similarityThreshold(...)} 从 {@code AiConfig} 里删掉，
 * 本用例立刻失败（阈值会退回默认的 0.0）。
 */
@DisplayName("AiConfig RAG 检索参数")
class AiConfigTest {

    /**
     * 测试：rag.top-k 与 rag.similarity-threshold 必须被真正用进检索请求
     * <p>
     * 刻意用与默认值（3 / 0.5）都不同的数字，避免"恰好相等"造成的假通过。
     */
    @Test
    @DisplayName("topK 与相似度下限都取自配置并传给向量库")
    void shouldApplyRagSearchOptionsFromConfig() {
        AiConfig config = new AiConfig();
        ReflectionTestUtils.setField(config, "ragTopK", 4);
        ReflectionTestUtils.setField(config, "ragSimilarityThreshold", 0.42);

        VectorStore vectorStore = mock(VectorStore.class);
        // 桩用 any()，捕获一律放在 verify 里 —— 把 capture() 写进 when() 时，
        // 若被测方法实际没被调用，只会得到一句含糊的 "No argument value was captured"
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        ChatClient chatClient = config.chatClient(new StubChatModel(), vectorStore, List.of());
        // ★ 必须取响应：ChatClient 的 call() 是惰性的，只有 chatResponse()/content() 才会
        //   真正执行 advisor 链与模型调用（线上代码同样是 .call().chatResponse()）。
        //   只写 .call() 会得到"零交互"，让测试看起来像"advisor 没装配"。
        chatClient.prompt().user("海淀区有多少工业固废？").call().chatResponse();

        // 先断言"检索确实发生了"：这本身也是 RAG 管道的核心契约
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());

        SearchRequest actual = captor.getValue();
        assertThat(actual.getTopK()).isEqualTo(4);
        // 关键：不是默认的 0.0（"全部接受"），否则无关问题也会带回垃圾片段
        assertThat(actual.getSimilarityThreshold()).isEqualTo(0.42);
        // 用户问题必须成为检索 query，否则检索的是空字符串
        assertThat(actual.getQuery()).isEqualTo("海淀区有多少工业固废？");
    }

    /**
     * 测试：容器里没有任何 {@code AiTool} 实现时也要能正常构建
     * <p>
     * 工具是可选能力（AI 模块本身不依赖任何业务模块），若空集合会让启动失败，
     * 就等于把"AI 问答"和"统计数据工具"强行绑在一起。
     */
    @Test
    @DisplayName("没有工具实现时仍可构建 ChatClient")
    void shouldBuildChatClientWithoutAnyTool() {
        AiConfig config = new AiConfig();
        ReflectionTestUtils.setField(config, "ragTopK", 3);
        ReflectionTestUtils.setField(config, "ragSimilarityThreshold", 0.5);

        ChatClient chatClient = config.chatClient(new StubChatModel(), mock(VectorStore.class), List.of());

        assertThat(chatClient).isNotNull();
        // 顺带确认空工具列表不会让调用链断裂（真的能跑完一次）
        assertThat(chatClient.prompt().user("固废怎么分类？").call().content()).isNotBlank();
    }

    /**
     * 测试：记忆窗口长度必须取自 {@code ai.memory.max-messages}
     * <p>
     * <b>为什么需要它</b>：{@code ChatMemoryAutoConfiguration} 也提供 {@code ChatMemory}
     * （框架默认 20 条窗口），且带 {@code @ConditionalOnMissingBean}；
     * 也就是说 <b>删掉 AiConfig#chatMemory 不会报任何错</b>，只会悄悄变成"记得 20 条"，
     * 每一轮对话都要把更多历史拼进提示词 —— 直接增加 token 费用与响应延迟，且没有任何症状。
     * <p>
     * 反事实：删掉 {@code .maxMessages(chatMemoryMaxMessages)}，窗口会退回 20，本用例失败。
     */
    @Test
    @DisplayName("记忆窗口长度取自 ai.memory.max-messages（而非框架默认 20）")
    void shouldApplyChatMemoryWindowFromConfig() {
        AiConfig config = new AiConfig();
        // 刻意用与框架默认值（20）不同的数字，避免"恰好相等"造成的假通过
        ReflectionTestUtils.setField(config, "chatMemoryMaxMessages", 6);

        // 窗口裁剪逻辑与存储介质无关，这里给一个内存仓储即可
        // （生产用的是落库实现 MybatisChatMemoryRepository，另有用例单独覆盖）
        ChatMemory memory = config.chatMemory(new InMemoryChatMemoryRepository());
        String conversationId = "user:1";

        memory.add(conversationId, new SystemMessage("系统提示词"));
        for (int i = 0; i < 9; i++) {
            memory.add(conversationId, new UserMessage("问题" + i));
        }

        List<Message> kept = memory.get(conversationId);
        assertThat(kept).as("窗口应被限制为配置的 6 条，而不是 20 条").hasSize(6);
        assertThat(kept.get(0)).as("系统消息不参与淘汰").isInstanceOf(SystemMessage.class);
        assertThat(kept.get(kept.size() - 1).getText()).as("保留的应是最新的消息").isEqualTo("问题8");
    }

    /**
     * 固定回答的对话模型桩 —— 让 RAG 调用链能离线跑完，不产生任何外部调用与费用
     */
    private static final class StubChatModel implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            return ChatResponse.builder()
                    .generations(List.of(new Generation(new AssistantMessage("这是一个测试回答"))))
                    .build();
        }

        /** 提供模型名，顺带满足 {@code ChatServiceImpl} 读取模型名的需要 */
        @Override
        public ChatOptions getDefaultOptions() {
            return OpenAiChatOptions.builder().model("stub-model").build();
        }
    }
}
