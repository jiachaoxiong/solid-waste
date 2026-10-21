package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.mapper.AiConversationMapper;
import com.solidwaste.ai.memory.MybatisChatMemoryRepository;
import com.solidwaste.ai.quota.AiQuotaPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code ChatServiceImpl} 多轮对话记忆的<b>回归测试</b>（仅登录用户）
 * <p>
 * <b>为什么必须走真实 advisor 链路</b>：多轮记忆不是"代码里有没有写"的问题，而是
 * 「{@code MessageChatMemoryAdvisor} 到底有没有被挂上、会话ID用的是谁、历史有没有真的拼进提示词」
 * 这三件事共同决定的。若把 {@code ChatClient} 打桩，advisor 根本不会执行，
 * 测试就变成在验证 mock 的行为；同时 {@code conversationId} 一旦漏传，
 * 框架是直接抛断言异常（{@code BaseChatMemoryAdvisor#getConversationId}）而不是静默降级，
 * 这类问题也只有真链路才会暴露。因此本测试只打桩最外层两个外部依赖（VectorStore / ChatModel），
 * 其余全部使用框架真实实现 —— 与 {@link ChatServiceImplSourceExtractionTest} 同一套思路。
 * <p>
 * <b>完全离线</b>：不打桩任何外部 API，不产生 Embedding 与对话生成费用。
 * <p>
 * <b>反事实验证（以下失败条数为实测，不是推测）</b>：
 * <ul>
 *   <li>把 {@code chat()} 里挂 advisor 的那段（含 {@code CONVERSATION_ID} 参数）删掉 →
 *       <b>6 条里失败 2 条</b>：{@code shouldRememberPreviousTurnForLoggedInUser}（记不住）
 *       与 {@code shouldRefuseToClearMemoryForAnonymousOrInvalidUser}（真实用户的记忆根本不存）。
 *       注意 {@code shouldForgetAfterClearMemory} 此时反而"通过" —— 完全没有记忆时
 *       "清空后不记得"是恒真的，所以它守不住"advisor 有没有挂上"，只能靠上面两条。</li>
 *   <li>把会话ID改成前端传入的 {@code sessionId} → <b>6 条里失败 4 条</b>：
 *       {@code shouldRememberPreviousTurnForLoggedInUser}、{@code shouldIsolateMemoryBetweenUsers}
 *       （同一 sessionId 的不同用户互相看到历史，即<b>越权读</b>）、
 *       {@code shouldNotRememberForAnonymousUser}（匿名也挂上了记忆）、
 *       {@code shouldForgetAfterClearMemory}（清的是 {@code user:7}，存的却是 {@code s1}）。</li>
 * </ul>
 */
@DisplayName("ChatServiceImpl 多轮对话记忆（真实 advisor 链路，仅登录用户）")
class ChatServiceMemoryTest {

    /** 记忆窗口：与 yml 默认值一致，便于用例中的轮次不会意外超出窗口 */
    private static final int MAX_MESSAGES = 10;

    private RecordingChatModel chatModel;
    private ChatMemory chatMemory;
    private MessageChatMemoryAdvisor memoryAdvisor;
    private ChatServiceImpl service;

    @BeforeEach
    void setUp() {
        chatModel = new RecordingChatModel();
        chatMemory = MessageWindowChatMemory.builder().maxMessages(MAX_MESSAGES).build();
        memoryAdvisor = MessageChatMemoryAdvisor.builder(chatMemory).build();
        // 不装 QuestionAnswerAdvisor：本类聚焦"记忆"，检索由 AiConfigTest 负责
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        // 企业配额端口用桩：resolve 未打桩即返回 null（不计量），本类不关心计费
        service = new ChatServiceImpl(chatClient, chatModel, mock(AiConversationMapper.class),
                new ObjectMapper(), chatMemory, memoryAdvisor, mock(AiQuotaPort.class),
                // 记忆仓储只在"用户中止回答"时被用来撤销提问；本类不覆盖中止场景
                mock(MybatisChatMemoryRepository.class));
    }

    /**
     * 登录用户：第二轮能记住第一轮，且<b>换 sessionId 也照样记得</b>
     * <p>
     * 后一个断言是本测试最关键的一条 —— 记忆的归属只由 {@code userId}（来自 JWT）决定，
     * 前端传来的 {@code sessionId} 完全不参与。若哪天有人把 sessionId 拼进会话ID，
     * 这条会立刻失败：那正是"任何人填一个别人的 sessionId 就能读到别人对话"的入口。
     */
    @Test
    @DisplayName("登录用户：第二轮记得第一轮，且换 sessionId 仍然记得")
    void shouldRememberPreviousTurnForLoggedInUser() {
        service.chat(7L, buildRequest("危险废物怎么转移？", "session-AAA", null));
        service.chat(7L, buildRequest("那需要准备什么材料？", "session-BBB", null));

        String secondPrompt = chatModel.promptTextOf(1);
        assertThat(secondPrompt)
                .as("上一轮的提问应作为历史消息进入本次提示词")
                .contains("危险废物怎么转移？")
                .as("上一轮的回答同样进入历史")
                .contains("回答#1")
                .as("本轮问题当然要在")
                .contains("那需要准备什么材料？");
    }

    /**
     * 匿名访客（userId = 0）：两轮之间没有任何记忆
     * <p>
     * 这不是"功能缺失"而是刻意的取舍：匿名接口的 sessionId 由前端生成、服务端无法验证归属，
     * 一旦据此记忆，就等于把"多轮上下文"变成一个无需登录的越权读接口。
     */
    @Test
    @DisplayName("匿名用户：即使用同一个 sessionId，也不存在任何记忆")
    void shouldNotRememberForAnonymousUser() {
        service.chat(0L, buildRequest("危险废物怎么转移？", "same-session", null));
        service.chat(0L, buildRequest("那需要准备什么材料？", "same-session", null));

        assertThat(chatModel.promptTextOf(1))
                .as("匿名请求不得携带任何历史消息")
                .doesNotContain("危险废物怎么转移？");
    }

    /**
     * 不同登录用户的记忆互相隔离 —— 即使他们带着同一个 sessionId
     */
    @Test
    @DisplayName("不同登录用户：同一 sessionId 也不串话")
    void shouldIsolateMemoryBetweenUsers() {
        service.chat(1L, buildRequest("用户一的私密问题", "shared-session", null));
        service.chat(2L, buildRequest("用户二的问题", "shared-session", null));

        assertThat(chatModel.promptTextOf(1))
                .as("用户二绝不能看到用户一的历史")
                .doesNotContain("用户一的私密问题");
    }

    /**
     * 清空记忆：清完之后不再记得旧内容（幂等）
     */
    @Test
    @DisplayName("清空记忆后不再记得旧内容，且重复清空仍是成功")
    void shouldForgetAfterClearMemory() {
        service.chat(7L, buildRequest("危险废物怎么转移？", "s1", null));

        assertThat(service.clearMemory(7L)).as("首次清空应返回 true").isTrue();
        service.chat(7L, buildRequest("那需要准备什么材料？", "s1", null));

        assertThat(chatModel.promptTextOf(1))
                .as("清空后不得再出现旧内容")
                .doesNotContain("危险废物怎么转移？");
        assertThat(service.clearMemory(7L)).as("本来就空，重复清空也应成功").isTrue();
    }

    /**
     * 匿名 / 非法身份的清空请求：返回 false，且<b>不得误伤别人的记忆</b>
     * <p>
     * "返回 false"只是表面要求，真正的风险是"用 0 或 null 当键去清了一个共享的记忆"——
     * 所以这里同时断言用户 7 的记忆在匿名清空之后依然完好。
     */
    @Test
    @DisplayName("匿名或非法身份清空记忆：返回 false 且不影响他人记忆")
    void shouldRefuseToClearMemoryForAnonymousOrInvalidUser() {
        service.chat(7L, buildRequest("危险废物怎么转移？", "s1", null));

        assertThat(service.clearMemory(0L)).isFalse();
        assertThat(service.clearMemory(null)).isFalse();
        assertThat(service.clearMemory(-1L)).isFalse();

        service.chat(7L, buildRequest("那需要准备什么材料？", "s1", null));
        assertThat(chatModel.promptTextOf(1))
                .as("非法身份的清空请求不能顺手清掉真实用户的记忆")
                .contains("危险废物怎么转移？");
    }

    /**
     * 注入历史之后，向量检索的查询仍然是<b>当前问题</b>
     * <p>
     * 这条锁住的是框架的默认 advisor 顺序（记忆 {@code order = Integer.MIN_VALUE + 1000}
     * 先于 {@code QuestionAnswerAdvisor} 的 {@code order = 0}）：
     * 先注入历史，检索仍取"最后一条 user 消息"＝当前问题，因此历史不会把检索带偏。
     * 若有人"顺手"把顺序对调（让检索先跑、再注入历史），本用例不会失败 ——
     * 但记忆里会开始写入"拼了知识库片段的完整提示词"，表现为记忆内容失真；
     * 因此这里同时断言检索查询干净，作为顺序正确的旁证。
     */
    @Test
    @DisplayName("注入历史后，向量检索的查询仍是当前问题（不被历史带偏）")
    void shouldRetrieveWithCurrentQuestionWhenHistoryPresent() {
        VectorStore vectorStore = mock(VectorStore.class);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore)
                        .searchRequest(SearchRequest.builder().topK(3).similarityThreshold(0.0).build())
                        .build())
                .build();
        ChatServiceImpl svc = new ChatServiceImpl(chatClient, chatModel, mock(AiConversationMapper.class),
                new ObjectMapper(), chatMemory, memoryAdvisor, mock(AiQuotaPort.class),
                mock(MybatisChatMemoryRepository.class));

        svc.chat(7L, buildRequest("危险废物怎么转移？", "s1", null));
        svc.chat(7L, buildRequest("那需要准备什么材料？", "s1", null));

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, times(2)).similaritySearch(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(SearchRequest::getQuery)
                .as("检索用的必须是当前问题，而不是历史里的旧问题")
                .containsExactly("危险废物怎么转移？", "那需要准备什么材料？");
    }

    // ==================== 辅助方法 ====================

    private ChatRequestDTO buildRequest(String question, String sessionId, Long kbId) {
        ChatRequestDTO request = new ChatRequestDTO();
        request.setQuestion(question);
        request.setSessionId(sessionId);
        request.setKbId(kbId);
        return request;
    }

    /**
     * 记录每次调用的对话模型桩 —— 让"提示词里到底有什么"可被断言
     * <p>
     * 回答文本带上调用序号（{@code 回答#N}），这样"上一轮的回答有没有进历史"
     * 可以用一个字符串断言出来，不需要猜框架拼进去的格式。
     */
    private static final class RecordingChatModel implements ChatModel {

        private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return ChatResponse.builder()
                    .generations(List.of(new Generation(new AssistantMessage("回答#" + prompts.size()))))
                    .build();
        }

        /**
         * 提供模型名：{@code ChatServiceImpl#resolveModelName} 会读它并落库，
         * 空实现会让每条对话记录的模型名都变成 {@code unknown}
         */
        @Override
        public ChatOptions getDefaultOptions() {
            return OpenAiChatOptions.builder().model("memory-test-model").build();
        }

        /** 第 index 次（从 0 起）调用实际送给模型的全部文本 */
        private String promptTextOf(int index) {
            return prompts.get(index).getInstructions().stream()
                    .map(Message::getText)
                    .collect(Collectors.joining("\n"));
        }
    }
}
