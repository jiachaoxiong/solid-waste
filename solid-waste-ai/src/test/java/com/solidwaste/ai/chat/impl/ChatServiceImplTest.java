package com.solidwaste.ai.chat.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solidwaste.ai.dto.ChatRequestDTO;
import com.solidwaste.ai.dto.ChatResponseVO;
import com.solidwaste.ai.entity.AiConversation;
import com.solidwaste.ai.mapper.AiConversationMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * ChatServiceImpl 单元测试 —— 测试 AI 智能客服的 RAG 对话流程
 * <p>
 * 使用 Mockito RETURNS_DEEP_STUBS 模拟 ChatClient fluent API 链。
 * 注意：Spring AI 1.0.0-M6 的 fluent API 包含 advisors() 等复杂重载方法，
 * DEEP_STUBS 难以精确匹配，因此只测试核心调用路径（无知识库过滤场景）。
 * <p>
 * <b>关于落库模型名的断言</b>：本测试不再断言某个写死的模型名，而是先让
 * {@code ChatModel#getDefaultOptions()} 返回一个<b>测试专用</b>的模型名
 * （{@value #CONFIGURED_MODEL}），再断言它被原样落库 —— 这证明了模型名来自配置读取，
 * 而不是代码里的字面量。若把实现改回硬编码，本断言立即失败。
 *
 * @author solid-waste
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ChatServiceImpl 单元测试")
class ChatServiceImplTest {

    /** 打桩的"配置中的模型名"：刻意用一个真实环境不可能出现的值，避免与硬编码值巧合相等 */
    private static final String CONFIGURED_MODEL = "configured-model-under-test";

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    /**
     * 对话模型桩 —— 只用于回答"当前配置的模型名是什么"
     * <p>
     * 用 {@code lenient()} 打桩：{@code resolveModelName} 是本类唯一的用途，
     * 但部分用例（例如断言异常传播的用例）不会走到它，严格模式下会报"多余打桩"。
     */
    @Mock
    private ChatModel chatModel;

    @Mock
    private AiConversationMapper conversationMapper;

    /**
     * 记忆存储桩 —— 本类只用于装配 advisor，不校验存储行为
     * <p>
     * 关于多轮记忆本身的测试（跨轮次是否真的记得、匿名是否没有记忆、清空是否生效）
     * 见 {@link ChatServiceMemoryTest}：那边走的是<b>真实 advisor 链路</b>，
     * 因为"记忆有没有生效"完全由框架代码决定，mock 掉 ChatClient 是验证不出来的。
     */
    @Mock
    private ChatMemory chatMemory;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ChatServiceImpl chatService;

    @BeforeEach
    void setUp() {
        lenient().when(chatModel.getDefaultOptions())
                .thenReturn(OpenAiChatOptions.builder().model(CONFIGURED_MODEL).build());
        chatService = new ChatServiceImpl(chatClient, chatModel, conversationMapper, objectMapper,
                chatMemory, MessageChatMemoryAdvisor.builder(chatMemory).build());
    }

    @Nested
    @DisplayName("智能客服对话 chat()")
    class ChatMethod {

        /**
         * 测试：无知识库过滤时正常返回回答并验证对话记录正确保存
         */
        @Test
        @DisplayName("全局检索对话 - 无知识库过滤时正常返回")
        void shouldChatWithoutKbId() {
            ChatRequestDTO request = buildRequest("什么是固废分类？", "session-001", null);

            ChatResponse mockResponse = mockChatResponse("固废分类包括工业固废、建筑垃圾、生活垃圾和危险废物四大类。");
            // 登录用户（userId > 0）的调用链比匿名多两跳：
            //   先挂记忆 advisor（advisors(Advisor...)），再传会话ID参数（advisors(Consumer)）
            // 因此这里的桩必须按"实际调用链的形状"搭出来 —— 少搭一跳就会得到
            // 一个深层桩返回的空响应，表现为"回答是 null"这种很难定位的失败。
            when(chatClient.prompt().system(anyString()).user(anyString())
                    .advisors(any(Advisor[].class))
                    .advisors(any(Consumer.class))
                    .call().chatResponse())
                    .thenReturn(mockResponse);

            ChatResponseVO result = chatService.chat(1L, request);

            assertThat(result).isNotNull();
            assertThat(result.getAnswer()).contains("固废分类");
            assertThat(result.getSessionId()).isEqualTo("session-001");

            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper, times(1)).insert(captor.capture());
            AiConversation saved = captor.getValue();
            assertThat(saved.getUserId()).isEqualTo(1L);
            assertThat(saved.getQuestion()).isEqualTo("什么是固废分类？");
            // 关键断言：落库的模型名等于"配置里那个"，而不是代码里的字面量
            assertThat(saved.getModel()).isEqualTo(CONFIGURED_MODEL);
        }

        /**
         * 测试：匿名用户（userId=0）对话正常返回
         */
        @Test
        @DisplayName("匿名用户对话 - userId=0 时正常返回")
        void shouldChatForAnonymousUser() {
            ChatRequestDTO request = buildRequest("如何使用平台？", "anon-session", null);

            ChatResponse mockResponse = mockChatResponse("您可以在平台上发布固废信息...");
            when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse())
                    .thenReturn(mockResponse);

            ChatResponseVO result = chatService.chat(0L, request);

            assertThat(result).isNotNull();

            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper).insert(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(0L);
        }

        /**
         * 测试：模型未配置模型名时，落库为 unknown 而不是某个具体模型名
         * <p>
         * 这是"宁可记不准，也不伪装成某个模型"的约定：把读不到配置的情况
         * 伪装成 {@code deepseek-flash} 会重现本次修复要消除的失真。
         */
        @Test
        @DisplayName("模型名缺失 - 落库为 unknown 且不影响回答返回")
        void shouldRecordUnknownModelWhenOptionsMissing() {
            when(chatModel.getDefaultOptions()).thenReturn(null);
            ChatRequestDTO request = buildRequest("固废怎么分类？", "session-002", null);

            ChatResponse mockResponse = mockChatResponse("按来源与性质分类。");
            when(chatClient.prompt().system(anyString()).user(anyString()).call().chatResponse())
                    .thenReturn(mockResponse);

            ChatResponseVO result = chatService.chat(0L, request);

            // 取不到模型名不应影响回答（LLM 已经生成、费用已经产生）
            assertThat(result.getAnswer()).isEqualTo("按来源与性质分类。");

            ArgumentCaptor<AiConversation> captor = ArgumentCaptor.forClass(AiConversation.class);
            verify(conversationMapper).insert(captor.capture());
            assertThat(captor.getValue().getModel()).isEqualTo("unknown");
        }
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
     * 构建 ChatResponse，使用 Spring AI 公开 API 确保版本兼容性
     * <p>
     * <b>刻意不用 Mockito 伪造 {@code ChatResponse}</b>：{@code ChatServiceImpl#extractSources}
     * 现在要从「响应级」元数据里取检索结果（{@code response.getMetadata().get(...)}），
     * 而 Mockito 对未 stub 的方法返回 {@code null}，会直接抛 NPE。
     * 用真实对象既能避免这个坑，也顺带保证了元数据容器真实存在（空容器）。
     */
    private ChatResponse mockChatResponse(String answerText) {
        Generation generation = new Generation(new AssistantMessage(answerText));
        return ChatResponse.builder()
                .generations(List.of(generation))
                .build();
    }
}
